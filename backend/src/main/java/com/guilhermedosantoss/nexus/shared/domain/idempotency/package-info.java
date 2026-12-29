/**
 * What makes a creation safe to repeat: the key that identifies one attempt and the fingerprint
 * that identifies what it asked for. In the shared kernel because {@code organizations} and {@code
 * payments} mean the same thing by them; each module keeps its own record of the attempts and its
 * own canonical form.
 */
package com.guilhermedosantoss.nexus.shared.domain.idempotency;
