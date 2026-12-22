package com.guilhermedosantoss.architecturefixture.violating.access.application.usecase;

/** A decision of the access module, published as a use case. */
public interface PermissionGate {

  boolean allows(String action);
}
