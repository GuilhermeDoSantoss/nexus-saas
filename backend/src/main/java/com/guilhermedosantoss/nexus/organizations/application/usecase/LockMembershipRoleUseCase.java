package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Optional;

/**
 * O papel que a identidade de {@code context} tem agora na organização dela, com a membership
 * travada contra mudança até o fim da transação atual ({@code PRJ-01}).
 *
 * <p>A requisição foi autorizada com o papel encontrado quando ela foi resolvida. Uma capacidade
 * cujo efeito não pode sobreviver a uma revogação ou a um rebaixamento confirmado durante a
 * requisição pergunta isto, na própria transação, e decide de novo com o papel devolvido: a
 * membership não pode mudar até essa transação terminar, então a decisão vale na confirmação.
 * {@code organizations} é o dono das memberships; os outros módulos perguntam por este caso de uso
 * e nunca leem a tabela.
 *
 * <p>Participa da transação de tenant de escrita de quem chama e nunca abre uma; chamado fora dela,
 * falha antes de ler. Uma espera por lock além do limite falha com um erro passageiro ({@code
 * 503}).
 *
 * @see com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard#decideForRole
 */
public interface LockMembershipRoleUseCase extends UseCase<TenantContext, Optional<TenantRole>> {}
