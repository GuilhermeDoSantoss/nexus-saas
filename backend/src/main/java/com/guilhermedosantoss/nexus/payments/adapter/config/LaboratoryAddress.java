package com.guilhermedosantoss.nexus.payments.adapter.config;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Se um endereço só pode ser de um laboratório: esta mesma máquina, ou um nome que nenhuma rede
 * pública resolve.
 *
 * <p>A pergunta é sobre a URL pública da aplicação porque essa não pode estar errada onde há
 * clientes: o login do navegador redireciona para ela, então uma instalação que dissesse ser {@code
 * localhost} não deixaria ninguém entrar. Já um profile ou uma flag podem ser copiados para
 * produção por engano, e nada falharia.
 */
final class LaboratoryAddress {

  // 127.0.0.0/8 escrito como quatro números. Um nome que só começa assim, como
  // 127.0.0.1.example.com, não é um.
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
        // Reservados pelas RFC 2606 e RFC 6761: nunca existem no sistema público de nomes.
        || name.endsWith(".localhost")
        || name.endsWith(".test")
        || name.endsWith(".invalid");
  }
}
