package io.github.guilhermedosantoss.architecturefixture.violating.billing.domain;

import org.springframework.util.StringUtils;

/** Violation: a domain type using a Spring utility. */
public record FrameworkCoupledInvoice(String number) {

  public boolean hasNumber() {
    return StringUtils.hasText(number);
  }
}
