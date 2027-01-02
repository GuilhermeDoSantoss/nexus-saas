package com.guilhermedosantoss.nexus.bootstrap.security;

import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jose.util.Resource;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Busca por HTTP o conjunto de chaves do provedor de identidade, dentro de limites fixos de tempo e
 * de tamanho.
 *
 * <p>Usa o recuperador da própria biblioteca JOSE, que aplica o limite de conexão, o de leitura e
 * um teto de bytes lidos; o cliente padrão do framework esperava 30 segundos e lia a resposta
 * inteira.
 *
 * <p>Limite de segurança: a exceção lançada numa falha descreve o TIPO dela (conexão recusada,
 * tempo esgotado, status HTTP, tamanho, documento inválido) e não leva causa. As causas produzidas
 * pelas camadas de HTTP e de JSON citam o que o provedor enviou, e a exceção chega ao log de erros:
 * uma página de erro, a resposta de um proxy ou uma pilha de chamadas do provedor não podem ser
 * copiadas para os logs da aplicação. Não anexe a causa nem reaproveite a mensagem dela aqui.
 */
final class HttpKeySetFetcher implements BoundedKeySetSource.KeySetFetcher {

  /**
   * Status de uma resposta fora de 2xx. O cliente da JDK o comunica como "Server returned HTTP
   * response code: 500 for URL: ..." antes de se chegar à conferência do próprio recuperador ("HTTP
   * 500: reason"); as duas formas são reconhecidas, e só os três dígitos são guardados.
   */
  private static final Pattern HTTP_STATUS =
      Pattern.compile("\\bHTTP (?:response code: )?(\\d{3})\\b");

  private static final String SIZE_LIMIT_MESSAGE = "Exceeded configured input limit";

  private final URL location;
  private final DefaultResourceRetriever retriever;

  HttpKeySetFetcher(URI location, IdentityProviderKeySettings settings) {
    this.location = toUrl(location);
    this.retriever =
        new DefaultResourceRetriever(
            Math.toIntExact(settings.connectTimeout().toMillis()),
            Math.toIntExact(settings.readTimeout().toMillis()),
            Math.toIntExact(settings.sizeLimit().toBytes()));
  }

  @Override
  public JWKSet fetch() throws RemoteKeySourceException {
    Resource resource;
    try {
      resource = retriever.retrieveResource(location);
    } catch (IOException failure) {
      throw unavailable(describe(failure));
    }
    try {
      return JWKSet.parse(resource.getContent());
    } catch (ParseException | RuntimeException invalid) {
      // RuntimeException também: o documento é escrito pelo provedor, e uma falha não checada que
      // escapasse daqui seria classificada pelo decodificador como token inválido (401), e não como
      // provedor indisponível (503), com uma mensagem que pode citar o documento.
      throw unavailable("the identity provider returned a document that is not a key set");
    }
  }

  private static String describe(IOException failure) {
    if (failure instanceof SocketTimeoutException) {
      return "the identity provider did not answer within the timeout";
    }
    if (failure instanceof ConnectException) {
      return "could not connect to the identity provider";
    }
    if (failure instanceof UnknownHostException) {
      return "could not resolve the identity provider host";
    }
    // É assim que o cliente da JDK comunica 404 e 410; a mensagem dele é a URL, não o corpo do
    // provedor. A causa comum é um realm ou um caminho errado no endereço configurado das chaves.
    if (failure instanceof FileNotFoundException) {
      return "no key set at the configured location (HTTP 404 or 410)";
    }
    String message = failure.getMessage() == null ? "" : failure.getMessage();
    Matcher status = HTTP_STATUS.matcher(message);
    if (status.find()) {
      return "the identity provider answered HTTP " + status.group(1);
    }
    if (message.startsWith(SIZE_LIMIT_MESSAGE)) {
      return "the key set exceeds the configured size limit";
    }
    return "could not read the key set (" + failure.getClass().getSimpleName() + ")";
  }

  private static RemoteKeySourceException unavailable(String reason) {
    return new RemoteKeySourceException("Identity provider key set unavailable: " + reason, null);
  }

  private static URL toUrl(URI location) {
    try {
      return location.toURL();
    } catch (MalformedURLException | IllegalArgumentException invalid) {
      throw new IllegalStateException("The identity provider key set location is not a URL");
    }
  }
}
