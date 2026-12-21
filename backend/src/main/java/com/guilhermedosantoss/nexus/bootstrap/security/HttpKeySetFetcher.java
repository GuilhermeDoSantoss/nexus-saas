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
 * Fetches the identity provider's key set over HTTP, within fixed time and size limits.
 *
 * <p>Uses the JOSE library's own retriever, which applies the connection timeout, the read timeout
 * and a cap on the bytes read; the framework's default client waited 30 seconds and read the whole
 * response.
 *
 * <p>Security boundary: the exception thrown on failure describes the KIND of failure (connection
 * refused, timeout, HTTP status, size, invalid document) and carries no cause. The causes produced
 * by the HTTP and JSON layers quote what the provider sent, and the exception reaches the error
 * log; an error page, a proxy's response or a stack trace from the provider must not be copied into
 * the application's logs. Do not attach the cause or reuse its message here.
 */
final class HttpKeySetFetcher implements BoundedKeySetSource.KeySetFetcher {

  /**
   * Status of a non-2xx answer. The JDK client reports it as "Server returned HTTP response code:
   * 500 for URL: ..." before the retriever's own check ("HTTP 500: reason") is reached; both forms
   * are recognised and only the three digits are kept.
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
      // RuntimeException too: the document is written by the provider, and an unchecked failure
      // escaping here would be classified by the decoder as an invalid token (401) instead of an
      // unavailable provider (503), with a message that may quote the document.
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
    // How the JDK client reports 404 and 410; its message is the URL, not the provider's body.
    // The usual cause is a wrong realm or path in the configured key-set location.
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
