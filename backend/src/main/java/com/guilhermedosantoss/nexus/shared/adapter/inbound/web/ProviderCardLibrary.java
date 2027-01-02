package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

/**
 * Se a página de contratação carrega a biblioteca com que o provedor de pagamento cifra um cartão
 * ({@code WEB-09}, {@code GOV-20}), e se essa biblioteca também conduz a confirmação do banco
 * ({@code PAY-09}).
 *
 * <p>Quem sabe disso é o módulo de pagamentos, e quem precisa saber é a segurança HTTP, que escreve
 * a política de conteúdo da página. Um não depende do outro: os dois dependem deste contrato. Sem
 * um provedor que peça cartão, nenhuma página desta aplicação pode carregar um script de fora.
 *
 * @param needed se algum meio de pagamento em uso exige um cartão cifrado pela página
 * @param authenticates se algum deles exige também a confirmação do banco, que abre na página
 *     endereços que o provedor não publica
 */
public record ProviderCardLibrary(boolean needed, boolean authenticates) {}
