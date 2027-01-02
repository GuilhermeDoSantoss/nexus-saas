package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.observability.CorrelationId;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/**
 * Monta todo problema da aplicação, para o contrato ser definido num lugar só. Em que formato um
 * problema sai é decidido depois ({@link ProblemRepresentation}).
 *
 * <p>Membros escritos em todo problema: {@code type}, {@code title}, {@code status}, {@code
 * detail}, {@code instance} e as extensões {@code code} e {@code correlationId}. Os de validação
 * acrescentam {@code details}. Nada mais é acrescentado, nunca: em particular, nem classe de
 * exceção, nem mensagem, pilha de chamadas ou horário, e é isso que mantém informação interna fora
 * das respostas.
 *
 * <p>Quem chama passa textos que já são seguros para publicar. Esta classe nunca lê uma exceção.
 */
@Component
class ProblemDetailFactory {

  static final String CODE = "code";
  static final String CORRELATION_ID = "correlationId";
  static final String DETAILS = "details";

  /** Tipo padrão da RFC 9457: o problema não tem outro significado além do status HTTP. */
  private static final URI DEFAULT_TYPE = URI.create("about:blank");

  /** Título de um problema de tipo padrão cujo status não tem texto registrado. */
  private static final String UNREGISTERED_STATUS_TITLE = "Client error";

  /** Um parâmetro de caminho: um ponto e vírgula e tudo até o fim do segmento. */
  private static final Pattern PATH_PARAMETERS = Pattern.compile(";[^/]*");

  private static final Pattern LEADING_SLASHES = Pattern.compile("^/{2,}");

  /** Problema de uma falha detectada pela própria plataforma. */
  ProblemDetail create(PlatformError error, HttpServletRequest request) {
    return create(error.type(), error.code(), error.detail(), request);
  }

  /**
   * Problema de uma falha da plataforma que nomeia os campos ou parâmetros recusados.
   *
   * @param violations os campos recusados; nunca contém os valores recusados
   */
  ProblemDetail create(
      PlatformError error, List<ProblemViolation> violations, HttpServletRequest request) {
    ProblemDetail problem = create(error, request);
    if (!violations.isEmpty()) {
      problem.setProperty(DETAILS, violations.stream().map(ProblemDetailFactory::asJson).toList());
    }
    return problem;
  }

  /**
   * Problema de uma falha de negócio comunicada por um módulo.
   *
   * @param detail texto que o módulo declarou seguro para quem chama
   */
  ProblemDetail create(
      ProblemType type, ErrorCode code, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(type.status(), detail);
    problem.setType(type.uri());
    problem.setTitle(type.title());
    return complete(problem, code, request);
  }

  /**
   * Problema de um status sem mais informação, comunicado pelo framework ou pelo contêiner de
   * servlets.
   *
   * <p>Um erro de quem chama que está fora do catálogo mantém o status e usa o tipo padrão da RFC
   * 9457 ({@code about:blank}, com o título igual ao texto do status HTTP), em vez de tomar
   * emprestado o tipo de outro status.
   *
   * <p>Os dois membros são escritos explicitamente. O framework deixa {@code type} vazio por padrão
   * e só deriva o título dos status que conhece, e um membro vazio é omitido do documento JSON, o
   * que quebraria a promessa de que todo erro leva os mesmos membros.
   */
  ProblemDetail forStatus(HttpStatusCode status, HttpServletRequest request) {
    PlatformError error = PlatformError.ofStatus(status);
    if (error == PlatformError.REQUEST_REJECTED
        && status.value() != error.type().status().value()) {
      ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, error.detail());
      problem.setType(DEFAULT_TYPE);
      HttpStatus registered = HttpStatus.resolve(status.value());
      problem.setTitle(
          registered == null ? UNREGISTERED_STATUS_TITLE : registered.getReasonPhrase());
      return complete(problem, error.code(), request);
    }
    return create(error, request);
  }

  private static ProblemDetail complete(
      ProblemDetail problem, ErrorCode code, HttpServletRequest request) {
    problem.setInstance(instanceOf(request));
    problem.setProperty(CODE, code.value());
    CorrelationId.of(request).ifPresent(id -> problem.setProperty(CORRELATION_ID, id));
    return problem;
  }

  /**
   * O caminho da requisição que falhou, reduzido ao que identifica o recurso.
   *
   * <p>O caminho é entrada de quem chama, devolvida no corpo de uma resposta. Por isso, tudo o que
   * não é preciso para identificar o recurso é removido:
   *
   * <ul>
   *   <li>a query string, que nunca faz parte de {@code getRequestURI()};
   *   <li>parâmetros de caminho ({@code ;nome=valor}), que são onde um contêiner de servlets aceita
   *       um identificador de sessão e que o firewall HTTP recusa por essa razão;
   *   <li>barras iniciais repetidas, porque {@code //host/caminho} é uma referência de rede: quem
   *       resolvesse {@code instance} leria {@code host} como autoridade.
   * </ul>
   *
   * <p>Nenhum limite de tamanho é aplicado aqui: o contêiner já limita a primeira linha da
   * requisição, e um caminho cortado nomearia outro recurso.
   *
   * <p>O caminho é o que o cliente pediu, também enquanto o contêiner monta a página de erro
   * ({@link OriginalRequest}).
   */
  private static URI instanceOf(HttpServletRequest request) {
    String rawPath = OriginalRequest.pathOf(request);
    if (rawPath == null) {
      // Uma requisição que o contêiner recusou antes de ler a primeira linha não tem caminho.
      return null;
    }
    String path = PATH_PARAMETERS.matcher(rawPath).replaceAll("");
    path = LEADING_SLASHES.matcher(path).replaceFirst("/");
    try {
      return URI.create(path);
    } catch (IllegalArgumentException unparseablePath) {
      // Uma ocorrência que não pode ser escrita como referência de URI é comunicada sem ela, em vez
      // de transformar um erro em outro.
      return null;
    }
  }

  private static Map<String, String> asJson(ProblemViolation violation) {
    Map<String, String> json = new LinkedHashMap<>();
    if (violation.field() != null) {
      json.put("field", violation.field());
    }
    json.put("code", violation.code());
    json.put("message", violation.message());
    return json;
  }
}
