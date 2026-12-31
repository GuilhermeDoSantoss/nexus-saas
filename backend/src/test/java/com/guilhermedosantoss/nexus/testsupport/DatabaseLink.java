package com.guilhermedosantoss.nexus.testsupport;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A ligação de rede entre a aplicação e o PostgreSQL, que um teste pode cortar em um ponto exato do
 * {@code COMMIT} (R-19).
 *
 * <p><strong>Por que existe.</strong> Derrubar a sessão pelo banco ({@code pg_terminate_backend})
 * não escolhe o instante: a transação ainda não tinha sido confirmada, sempre. A dúvida que importa
 * é a outra, em que o banco confirmou e a resposta se perdeu, e ela só acontece na rede. Este
 * intermediário fica no meio da conexão, lê as mensagens do protocolo do PostgreSQL e corta antes
 * de o {@code COMMIT} chegar ao servidor ou depois de o servidor tê-lo aplicado.
 *
 * <p><strong>O que ele não altera.</strong> Nenhuma mensagem é modificada, criada ou reordenada; só
 * deixam de ser entregues as que vêm depois do corte. O TLS é recusado, como o PostgreSQL dos
 * testes já faria, porque o conteúdo precisa ser lido.
 *
 * <p><strong>Só transações de escrita contam.</strong> Uma requisição também confirma transações de
 * leitura (a resolução da organização, a autorização). Elas começam com {@code BEGIN READ ONLY} e
 * são ignoradas, para o corte cair sempre na gravação que o teste quer estudar.
 */
public final class DatabaseLink implements AutoCloseable {

  /** Em que ponto do {@code COMMIT} a conexão é cortada. */
  public enum Cut {
    /** O {@code COMMIT} nunca chega ao banco, que desfaz a transação ao ver a conexão cair. */
    BEFORE_THE_COMMIT_ARRIVES,
    /** O banco confirma, e a resposta nunca chega à aplicação. */
    AFTER_THE_COMMIT_IS_APPLIED,
    /** O banco confirma, e a conexão fica aberta e muda: ninguém avisa que a resposta se perdeu. */
    SILENCE_AFTER_THE_COMMIT_IS_APPLIED
  }

  private static final int SSL_REQUEST = 80877103;
  private static final int GSS_ENCRYPTION_REQUEST = 80877104;
  private static final int CANCEL_REQUEST = 80877102;
  private static final byte REFUSED = 'N';

  private final ServerSocket door;
  private final String host;
  private final int port;
  private final Set<Socket> open = ConcurrentHashMap.newKeySet();

  /** O corte pedido e quantas gravações ainda passam antes dele. Consumido uma única vez. */
  private final AtomicReference<Cut> armed = new AtomicReference<>();

  /**
   * O comando que derruba a conexão.
   *
   * @param fragment um trecho do texto dele
   * @param executed se o banco chega a executá-lo antes de a conexão cair
   */
  private record DoomedStatement(String fragment, boolean executed) {}

  private final AtomicReference<DoomedStatement> doomedStatement = new AtomicReference<>();

  private final AtomicInteger writesToLetThrough = new AtomicInteger();
  private final AtomicInteger cuts = new AtomicInteger();

  private DatabaseLink(ServerSocket door, String host, int port) {
    this.door = door;
    this.host = host;
    this.port = port;
  }

  /** Abre uma ligação para o banco de {@code jdbcUrl}, em uma porta livre desta máquina. */
  public static DatabaseLink to(String jdbcUrl) {
    URI target = URI.create(jdbcUrl.substring("jdbc:".length()));
    try {
      DatabaseLink link =
          new DatabaseLink(
              new ServerSocket(0, 50, InetAddress.getLoopbackAddress()),
              target.getHost(),
              target.getPort());
      Thread.ofVirtual().name("database-link").start(link::accept);
      return link;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** O endereço do mesmo banco por dentro desta ligação. */
  public String jdbcUrl(String database) {
    return "jdbc:postgresql://127.0.0.1:%d/%s".formatted(door.getLocalPort(), database);
  }

  /** Corta a próxima transação de escrita que for confirmada por esta ligação. */
  public void cutNextWrite(Cut cut) {
    cutWriteAfter(0, cut);
  }

  /**
   * Deixa passar {@code writes} transações de escrita e corta a seguinte: para uma operação que
   * confirma mais de uma, como a compra.
   */
  public void cutWriteAfter(int writes, Cut cut) {
    cuts.set(0);
    writesToLetThrough.set(writes);
    armed.set(cut);
  }

  /**
   * Corta a conexão quando a aplicação for executar um comando que contém {@code fragment}, antes
   * de ele chegar ao banco.
   */
  public void cutTheStatementWith(String fragment) {
    cuts.set(0);
    doomedStatement.set(new DoomedStatement(fragment, false));
  }

  /**
   * Entrega ao banco o comando que contém {@code fragment} e corta a conexão no lugar da resposta.
   * Fora de uma transação ele se confirma sozinho: fica gravado, e a aplicação não fica sabendo.
   */
  public void loseTheAnswerTo(String fragment) {
    cuts.set(0);
    doomedStatement.set(new DoomedStatement(fragment, true));
  }

  /** Quantos cortes aconteceram desde o último pedido: zero significa que o teste nada provou. */
  public int cuts() {
    return cuts.get();
  }

  /** Desiste de um corte que ainda não aconteceu, para ele não atingir o teste seguinte. */
  public void disarm() {
    armed.set(null);
    doomedStatement.set(null);
  }

  @Override
  public void close() {
    disarm();
    closeQuietly(door);
    open.forEach(DatabaseLink::closeQuietly);
  }

  private void accept() {
    while (!door.isClosed()) {
      try {
        Socket application = door.accept();
        Thread.ofVirtual()
            .name("database-link-session")
            .start(() -> new Session(application).run());
      } catch (IOException closed) {
        return;
      }
    }
  }

  /** Decide, para a gravação que está sendo confirmada agora, se é a que deve ser cortada. */
  private Cut takeCut() {
    if (armed.get() == null || writesToLetThrough.getAndDecrement() > 0) {
      return null;
    }
    Cut cut = armed.getAndSet(null);
    if (cut != null) {
      cuts.incrementAndGet();
    }
    return cut;
  }

  /** O corte pedido para este comando, ou {@code null}. Consumido uma única vez. */
  private DoomedStatement takeDoomed(String sql) {
    DoomedStatement doomed = doomedStatement.get();
    if (doomed == null || !sql.contains(doomed.fragment())) {
      return null;
    }
    doomedStatement.set(null);
    cuts.incrementAndGet();
    return doomed;
  }

  private static void closeQuietly(AutoCloseable resource) {
    try {
      resource.close();
    } catch (Exception alreadyClosed) {
      // Fechar duas vezes, ou fechar o que o outro lado já fechou, não é um problema aqui.
    }
  }

  /** Uma conexão da aplicação e a conexão correspondente com o banco. */
  private final class Session {

    private final Socket application;

    /** Os comandos preparados desta conexão: o driver passa a enviar só o nome depois de alguns. */
    private final Map<String, String> prepared = new HashMap<>();

    private boolean readOnly;

    /** O corte a aplicar quando o banco responder ao comando que já foi entregue. */
    private volatile Cut pending;

    private Session(Socket application) {
      this.application = application;
    }

    private void run() {
      open.add(application);
      try (Socket database = new Socket(host, port)) {
        open.add(database);
        application.setTcpNoDelay(true);
        database.setTcpNoDelay(true);
        DataInputStream requests = new DataInputStream(application.getInputStream());
        DataOutputStream toDatabase = new DataOutputStream(database.getOutputStream());
        if (!startUp(requests, toDatabase)) {
          return;
        }
        Thread.ofVirtual().name("database-link-answers").start(() -> deliverAnswers(database));
        while (true) {
          byte type = requests.readByte();
          byte[] content = content(requests);
          String sql = executed(type, content);
          DoomedStatement doomed = takeDoomed(sql);
          if (doomed != null) {
            if (!doomed.executed()) {
              return;
            }
            pending = Cut.AFTER_THE_COMMIT_IS_APPLIED;
          } else if (isWriteCommit(sql)) {
            Cut cut = takeCut();
            if (cut == Cut.BEFORE_THE_COMMIT_ARRIVES) {
              return;
            }
            pending = cut;
          }
          send(toDatabase, type, content);
        }
      } catch (IOException disconnected) {
        // Um dos lados foi embora: o outro é fechado abaixo, como uma rede de verdade faria.
      } finally {
        closeQuietly(application);
      }
    }

    /**
     * A abertura da conexão, cujas mensagens não têm tipo. Devolve falso para um pedido de
     * cancelamento, que é entregue e encerra a conexão.
     */
    private boolean startUp(DataInputStream requests, DataOutputStream toDatabase)
        throws IOException {
      while (true) {
        byte[] content = content(requests);
        int code = ByteBuffer.wrap(content).getInt();
        if (code == SSL_REQUEST || code == GSS_ENCRYPTION_REQUEST) {
          application.getOutputStream().write(REFUSED);
          continue;
        }
        toDatabase.writeInt(content.length + Integer.BYTES);
        toDatabase.write(content);
        toDatabase.flush();
        return code != CANCEL_REQUEST;
      }
    }

    /** Entrega as respostas do banco até a do comando cortado, que não é entregue. */
    private void deliverAnswers(Socket database) {
      try {
        DataInputStream answers = new DataInputStream(database.getInputStream());
        DataOutputStream toApplication = new DataOutputStream(application.getOutputStream());
        while (true) {
          byte type = answers.readByte();
          byte[] content = content(answers);
          if (pending == null) {
            send(toApplication, type, content);
          } else if (type == 'Z' && pending == Cut.AFTER_THE_COMMIT_IS_APPLIED) {
            // "ReadyForQuery": o banco terminou o comando e está livre. O que ele gravou, gravou.
            closeQuietly(application);
            return;
          }
        }
      } catch (IOException disconnected) {
        closeQuietly(application);
      }
    }

    /**
     * O comando que a mensagem manda executar, ou vazio. O driver usa o protocolo estendido: o
     * texto chega uma vez, em "Parse", e cada execução cita o nome do comando, em "Bind".
     */
    private String executed(byte type, byte[] content) {
      return switch (type) {
        case 'Q' -> textAt(content, 0);
        case 'B' -> prepared.getOrDefault(textAt(content, textAt(content, 0).length() + 1), "");
        case 'P' -> {
          String name = textAt(content, 0);
          prepared.put(name, textAt(content, name.length() + 1));
          yield "";
        }
        default -> "";
      };
    }

    /** Acompanha o modo da transação e reconhece a confirmação de uma que podia gravar. */
    private boolean isWriteCommit(String sql) {
      String command = sql.strip().toUpperCase(Locale.ROOT);
      if (command.startsWith("BEGIN")) {
        readOnly = command.contains("READ ONLY");
      }
      return command.equals("COMMIT") && !readOnly;
    }

    /** O texto terminado em zero que começa em {@code start}. */
    private static String textAt(byte[] content, int start) {
      int end = start;
      while (content[end] != 0) {
        end++;
      }
      // Um byte por caractere: o comprimento do texto é a distância até o próximo.
      return new String(content, start, end - start, StandardCharsets.ISO_8859_1);
    }

    private static byte[] content(DataInputStream from) throws IOException {
      byte[] content = new byte[from.readInt() - Integer.BYTES];
      from.readFully(content);
      return content;
    }

    private static void send(DataOutputStream to, byte type, byte[] content) throws IOException {
      ByteBuffer message = ByteBuffer.allocate(1 + Integer.BYTES + content.length);
      message.put(type).putInt(content.length + Integer.BYTES).put(content);
      to.write(message.array());
      to.flush();
    }
  }
}
