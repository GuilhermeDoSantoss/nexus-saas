package com.guilhermedosantoss.nexus.shared.application.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Covers the only behaviour the port itself implements: {@code run} is the read-write {@code
 * execute} without a result, so both share one set of transaction rules.
 */
class TenantTransactionRunnerTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

  /** Records how the port was used and runs the work directly, with no transaction at all. */
  private static final class RecordingRunner implements TenantTransactionRunner {
    private final List<String> calls = new ArrayList<>();

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      calls.add("execute:" + context.tenantId());
      return work.get();
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      calls.add("read:" + context.tenantId());
      return work.get();
    }
  }

  @Test
  void runDelegatesToTheReadWriteTransaction() {
    RecordingRunner runner = new RecordingRunner();
    List<String> effects = new ArrayList<>();

    runner.run(CONTEXT, () -> effects.add("done"));

    assertThat(runner.calls).containsExactly("execute:" + CONTEXT.tenantId());
    assertThat(effects).containsExactly("done");
  }

  @Test
  void runPropagatesTheFailureOfTheWork() {
    RecordingRunner runner = new RecordingRunner();
    IllegalStateException failure = new IllegalStateException("work failed");

    assertThatThrownBy(() ->
            runner.run(
                CONTEXT,
                () -> {
                  throw failure;
                }))
        .isSameAs(failure);
  }
}
