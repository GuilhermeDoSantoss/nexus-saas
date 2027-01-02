package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.LockedMemberPair;
import com.guilhermedosantoss.nexus.organizations.application.dto.MemberPairQuery;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Os papéis que quem chama e uma outra identidade têm agora na organização deles, com as duas
 * memberships travadas contra mudança até o fim da transação atual ({@code PRJ-05}).
 *
 * <p>É para uma capacidade que age sobre outro membro e não pode sobreviver a uma revogação ou a um
 * rebaixamento de qualquer um dos dois confirmado durante a requisição: colocar alguém num projeto
 * exige que a autoridade de quem chama e a membership ativa do alvo valham na confirmação. As duas
 * linhas são travadas num comando só, na ordem da identidade, a mesma da administração de membros,
 * então duas requisições assim nunca esperam uma pela outra em ciclo. {@code organizations} é o
 * dono das memberships; os outros módulos perguntam por este caso de uso e nunca leem a tabela.
 *
 * <p>Participa da transação de tenant de escrita de quem chama e nunca abre uma. Uma espera por
 * lock além do limite falha com um erro passageiro ({@code 503}).
 */
public interface LockMemberPairUseCase extends UseCase<MemberPairQuery, LockedMemberPair> {}
