package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import java.util.OptionalLong;

/**
 * How many active members the organization has, for whoever may see who they are ({@code WEB-05}).
 *
 * <p>The number follows the list it summarizes: allowed by {@code MEMBER_LIST_COLLABORATORS}, like
 * {@link ListCollaboratorsUseCase}. A role the matrix does not let see the collaborators gets an
 * empty answer instead of a refusal, because the number is one part of a larger reading (the
 * organization's summary) that such a role may still make; the empty answer says "not yours to
 * know", never "zero".
 *
 * <p>Joins the tenant transaction of the caller when there is one, so another module can compose it
 * with its own reading without a second connection.
 */
public interface CountCollaboratorsUseCase extends UseCase<TenantAccess, OptionalLong> {}
