/**
 * Application layer of the {@code shared} module: use cases (inbound ports), outbound ports and the
 * input/output records exchanged with callers.
 *
 * <p>Framework-free. Because this module is the shared kernel, every package of this layer ({@code
 * usecase}, {@code dto} and {@code port}) is part of the contract other modules build on.
 */
package com.guilhermedosantoss.nexus.shared.application;
