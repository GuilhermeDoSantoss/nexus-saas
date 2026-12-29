package com.guilhermedosantoss.nexus.payments.adapter.config;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Whether an address can only be one of a laboratory: this same machine, or a name that no public
 * network resolves.
 *
 * <p>The question is about the public base URL of the application because that one cannot be wrong
 * where customers are: the browser login redirects to it, so an installation that claimed to be
 * {@code localhost} would let nobody in. A profile or a flag, on the other hand, can be copied to
 * production by mistake and nothing would fail.
 */
final class LaboratoryAddress {

  // 127.0.0.0/8 written as four numbers. A name that only begins like it, such as
  // 127.0.0.1.example.com, is not one.
  private static final Pattern IPV4_LOOPBACK = Pattern.compile("127(\\.[0-9]{1,3}){3}");

  private LaboratoryAddress() {}

  static boolean matches(URI baseUrl) {
    String host = baseUrl.getHost();
    if (host == null) {
      return false;
    }
    String name = host.toLowerCase(Locale.ROOT);
    return name.equals("localhost")
        || name.equals("[::1]")
        || IPV4_LOOPBACK.matcher(name).matches()
        // Reserved by RFC 2606 and RFC 6761: they never exist in the public name system.
        || name.endsWith(".localhost")
        || name.endsWith(".test")
        || name.endsWith(".invalid");
  }
}
