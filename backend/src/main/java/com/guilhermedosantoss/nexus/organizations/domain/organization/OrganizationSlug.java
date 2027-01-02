package com.guilhermedosantoss.nexus.organizations.domain.organization;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * O endereço curto, único em toda a plataforma e legível de uma organização, como {@code
 * agencia-lume}.
 *
 * <p>Contrato: letras ASCII minúsculas e algarismos em grupos separados por hífens isolados, de 3 a
 * 63 caracteres, sem hífen no começo nem no fim. O Blueprint exige um slug único e não diz o
 * formato; este foi escolhido porque é seguro num caminho de URL, num nome de arquivo e num rótulo
 * de DNS sem escape (63 é o limite do rótulo de DNS) e porque cada valor tem exatamente uma grafia.
 *
 * <p>A entrada é normalizada antes da validação de exatamente duas formas: os espaços das pontas
 * são retirados e as letras vão para minúsculas com {@link Locale#ROOT}, para o resultado não
 * depender do idioma do servidor. Nada é transliterado: "agência" é recusado, e não transformado em
 * silêncio em "agencia", porque uma grafia adivinhada poderia coincidir com o slug de outra
 * organização.
 *
 * <p><b>Um slug nunca autoriza nada.</b> A organização é resolvida do identificador na rota e da
 * membership de quem chama; o slug é só um rótulo (Blueprint: nunca confiar só em um slug).
 *
 * <p>A unicidade é imposta pelo banco ({@code tenants_slug_key}); a validade é imposta duas vezes,
 * aqui e pela constraint {@code tenants_slug_valid}, que têm de continuar idênticas.
 *
 * @param value o slug na forma canônica
 */
public record OrganizationSlug(String value) {

  public static final int MINIMUM_LENGTH = 3;
  public static final int MAXIMUM_LENGTH = 63;

  /** Letras minúsculas e algarismos em grupos unidos por hífens isolados; publicado pela API. */
  public static final String FORMAT_PATTERN = "^[a-z0-9]+(-[a-z0-9]+)*$";

  private static final Pattern FORMAT = Pattern.compile(FORMAT_PATTERN);

  /**
   * Só aceita a forma canônica; para entrada, use {@link #of(String)}.
   *
   * @throws InvalidOrganizationSlugException se o valor não é um slug canônico
   */
  public OrganizationSlug {
    if (value == null
        || value.length() < MINIMUM_LENGTH
        || value.length() > MAXIMUM_LENGTH
        || !FORMAT.matcher(value).matches()) {
      throw new InvalidOrganizationSlugException();
    }
  }

  /**
   * Normaliza (apara e passa para minúsculas) e valida um slug vindo de fora.
   *
   * @throws InvalidOrganizationSlugException se o texto normalizado não é um slug válido
   */
  public static OrganizationSlug of(String text) {
    if (text == null) {
      throw new InvalidOrganizationSlugException();
    }
    return new OrganizationSlug(text.strip().toLowerCase(Locale.ROOT));
  }

  @Override
  public String toString() {
    return value;
  }
}
