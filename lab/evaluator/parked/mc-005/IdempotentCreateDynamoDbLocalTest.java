package jc121f1.lab;

import jc121f1.lab.IdempotentCreateApiTest.Harness;
import jc121f1.lab.IdempotentCreateApiTest.Reply;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pinned evaluator suite for the MC-005 idempotent instance create slice (cases 16-17), checked
 * against the store on DynamoDB Local. Lab-owned: candidates must not edit this file.
 */
@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
@TestMethodOrder(MethodOrderer.MethodName.class)
class IdempotentCreateDynamoDbLocalTest {
    private static final int PARALLEL_CREATES = 8;

    private Harness harness;

    @BeforeEach
    void setUp() {
        harness = Harness.start();
    }

    @AfterEach
    void tearDown() {
        harness.close();
    }

    @Test
    @DisplayName("16: parallel creates with the same account, token and parameters make exactly one instance")
    void case16_parallelCreatesWithOneTokenMakeOneInstance() throws Exception {
        String name = harness.uniqueName("parallel");
        String request = IdempotentCreateApiTest.body(name, 2, 1024, "parallel-1");
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(PARALLEL_CREATES);
        try {
            List<CompletableFuture<Reply>> replies = IntStream.range(0, PARALLEL_CREATES)
                    .mapToObj(ignored -> CompletableFuture.supplyAsync(() -> {
                        try {
                            gate.await();
                            return harness.create(IdempotentCreateApiTest.TOKEN_A, request);
                        } catch (Exception error) {
                            throw new IllegalStateException(error);
                        }
                    }, pool))
                    .toList();
            gate.countDown();
            CompletableFuture.allOf(replies.toArray(CompletableFuture[]::new)).get(60, TimeUnit.SECONDS);

            List<Reply> results = replies.stream().map(CompletableFuture::join).toList();
            assertThat(results).allSatisfy(reply -> assertThat(reply.status()).as(reply.toString()).isEqualTo(200));
            List<String> ids = results.stream().map(reply -> reply.json().path("id").asText()).distinct().toList();
            assertThat(ids).hasSize(1);
            assertThat(ids.getFirst()).startsWith("i-");

            List<Instance> records = harness.recordsForAccount(IdempotentCreateApiTest.ACCOUNT_A);
            assertThat(records).extracting(Instance::id).containsExactly(ids.getFirst());
            assertThat(harness.recordsNamed(name)).hasSize(1);
            harness.awaitBackendCounts(1, 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("17: existing tokenless rows still list, update and delete unchanged")
    void case17_tokenlessRowsKeepWorking() {
        DynamoDbInstanceStore store = harness.store();
        Instance first = store.create(tokenless("legacy-a")).join();
        Instance second = store.create(tokenless("legacy-b")).join();

        assertThat(harness.rawItem(first.id())).doesNotContainKey("clientToken");
        assertThat(harness.rawItem(second.id())).doesNotContainKey("clientToken");
        assertThat(store.list().join()).extracting(Instance::id)
                .containsExactlyInAnyOrder(first.id(), second.id());

        Instance running = store.update(first, first.toBuilder().state(InstanceState.RUNNING).build()).join();
        assertThat(running.revision()).isEqualTo(1L);
        Instance reread = store.get(first.id(), true).join().orElseThrow();
        assertThat(reread.state()).isEqualTo(InstanceState.RUNNING);
        assertThat(reread.name()).isEqualTo(first.name());
        assertThat(reread.cpu()).isEqualTo(first.cpu());
        assertThat(reread.memory()).isEqualTo(first.memory());
        assertThat(reread.accountId()).isEqualTo(first.accountId());
        assertThat(harness.rawItem(first.id())).doesNotContainKey("clientToken");

        store.delete(running).join();
        store.delete(second).join();
        assertThat(store.list().join()).isEmpty();

        // Deleting released the unique-name reservations, as before.
        Instance reused = store.create(tokenless("reuse").toBuilder().name(first.name()).build()).join();
        assertThat(store.getByName(first.name()).join()).map(Instance::id).contains(reused.id());
    }

    private Instance tokenless(String label) {
        return Instance.builder()
                .id("i-" + UUID.randomUUID())
                .name(harness.uniqueName(label))
                .cpu(1)
                .memory(512)
                .accountId(IdempotentCreateApiTest.ACCOUNT_A)
                .state(InstanceState.STOPPED)
                .createdAt(Instant.parse("2026-01-01T00:00:00Z"))
                .build();
    }
}
