package com.guilhermedosantoss.nexus.shared.adapter.inbound.web;

/**
 * Se a página de contratação carrega a biblioteca com que o provedor de pagamento cifra um cartão
 * ({@code WEB-09}, {@code GOV-20}).
 *
 * <p>Quem sabe disso é o módulo de pagamentos, e quem precisa saber é a segurança HTTP, que escreve
 * a política de conteúdo da página. Um não depende do outro: os dois dependem deste contrato. Sem
 * um provedor que peça cartão, nenhuma página desta aplicação pode carregar um script de fora.
 *
 * @param needed se algum meio de pagamento em uso exige um cartão cifrado pela página
 */
public record ProviderCardLibrary(boolean needed) {}
