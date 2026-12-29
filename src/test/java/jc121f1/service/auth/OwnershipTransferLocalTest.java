package jc121f1.service.auth;

import jc121f1.model.auth.dao.Account;
import jc121f1.model.auth.dao.User;
import jc121f1.services.auth.store.nosql.DynamoDbAccountStore;
import jc121f1.services.auth.store.nosql.DynamoDbUserStore;
import jc121f1.services.authz.exceptions.PolicyConflictException;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;

import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
class OwnershipTransferLocalTest {
    private final String accountTable = "OwnershipAccounts-" + UUID.randomUUID();
    private final String userTable = "OwnershipUsers-" + UUID.randomUUID();
    private DynamoDbAsyncClient client;
    private DynamoDbAccountStore accounts;
    private DynamoDbUserStore users;

    @BeforeAll
    void initialize() {
        client = DynamoDbAsyncClient.builder().endpointOverride(URI.create("http://localhost:8000"))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("dummy", "dummy"))).build();
        users = new DynamoDbUserStore(client, userTable);
        accounts = new DynamoDbAccountStore(client, users, accountTable);
        users.initialize().join();
        accounts.initialize().join();
    }

    @AfterAll
    void cleanup() {
        if (client != null) {
            try {
                client.deleteTable(request -> request.tableName(accountTable)).join();
                client.deleteTable(request -> request.tableName(userTable)).join();
            } finally {
                client.close();
            }
        }
    }

    @Test
    void competing_transfers_and_owner_deletion_are_atomic() {
        Fixture fixture = fixture();
        CompletableFuture<Account> first = accounts.transferOwnership(fixture.account, fixture.second, Instant.now());
        CompletableFuture<Account> second = accounts.transferOwnership(fixture.account, fixture.third, Instant.now());
        int successes = 0;
        for (CompletableFuture<Account> write : List.of(first, second)) {
            try {
                write.join();
                successes++;
            } catch (RuntimeException error) {
                Assertions.assertThat(error).hasCauseInstanceOf(PolicyConflictException.class);
            }
        }
        Assertions.assertThat(successes).isEqualTo(1);
        String winner = accounts.get(fixture.account.accountId(), true).join().orElseThrow().ownerId();
        Assertions.assertThat(winner).isIn(fixture.second.userId(), fixture.third.userId());
        User current = winner.equals(fixture.second.userId()) ? fixture.second : fixture.third;
        Assertions.assertThatThrownBy(() -> accounts.deleteUserIfNotOwner(current).join())
                .hasCauseInstanceOf(PolicyConflictException.class);
        Assertions.assertThat(users.get(current.userId(), true).join()).isPresent();
        accounts.deleteUserIfNotOwner(fixture.first).join();
        Assertions.assertThat(users.get(fixture.first.userId(), true).join()).isEmpty();
    }

    @Test
    void deleting_proposed_owner_before_transfer_conflicts_without_changing_owner() {
        Fixture fixture = fixture();
        accounts.deleteUserIfNotOwner(fixture.second).join();
        Assertions.assertThatThrownBy(() -> accounts.transferOwnership(fixture.account, fixture.second, Instant.now()).join())
                .hasCauseInstanceOf(PolicyConflictException.class);
        Assertions.assertThat(accounts.get(fixture.account.accountId(), true).join().orElseThrow().ownerId())
                .isEqualTo(fixture.first.userId());
    }

    @Test
    void transfer_and_proposed_owner_deletion_cannot_both_commit() {
        Fixture fixture = fixture();
        CompletableFuture<Account> transfer = accounts.transferOwnership(fixture.account, fixture.second, Instant.now());
        CompletableFuture<Void> deletion = accounts.deleteUserIfNotOwner(fixture.second);
        try {
            transfer.join();
        } catch (RuntimeException error) {
            Assertions.assertThat(error).hasCauseInstanceOf(PolicyConflictException.class);
        }
        try {
            deletion.join();
        } catch (RuntimeException error) {
            Assertions.assertThat(error).hasCauseInstanceOf(PolicyConflictException.class);
        }
        String ownerId = accounts.get(fixture.account.accountId(), true).join().orElseThrow().ownerId();
        Assertions.assertThat(users.get(ownerId, true).join()).isPresent();
        Assertions.assertThat(ownerId.equals(fixture.second.userId())
                && users.get(fixture.second.userId(), true).join().isEmpty()).isFalse();
    }

    @Test
    void losing_the_first_transaction_reply_leaves_both_records_and_prevents_replay() {
        var interrupted = Mockito.mock(DynamoDbAsyncClient.class, AdditionalAnswers.delegatesTo(client));
        var lost = new IllegalStateException("Lost transaction reply");
        Mockito.doAnswer(call -> client.transactWriteItems(call.getArgument(0, TransactWriteItemsRequest.class))
                .thenCompose(response -> CompletableFuture.failedFuture(lost)))
                .when(interrupted).transactWriteItems(Mockito.any(TransactWriteItemsRequest.class));
        var uncertain = new DynamoDbAccountStore(interrupted, users, accountTable);
        User owner = user("a-" + UUID.randomUUID());
        Assertions.assertThatThrownBy(() -> uncertain.createWithOwner(account(owner), owner).join()).hasCause(lost);
        Assertions.assertThat(accounts.get(owner.accountId()).join().orElseThrow().ownerId()).isEqualTo(owner.userId());
        Assertions.assertThat(users.get(owner.userId()).join()).contains(owner);
        User replay = user("a-" + UUID.randomUUID()).toBuilder().email(owner.email()).build();
        Assertions.assertThatThrownBy(() -> accounts.createWithOwner(account(replay), replay).join())
                .hasCauseInstanceOf(TransactionCanceledException.class);
        Assertions.assertThat(accounts.get(replay.accountId()).join()).isEmpty();
        Assertions.assertThat(users.get(replay.userId()).join()).isEmpty();
    }

    @Test
    void competing_registrations_commit_one_pair_and_release_the_losing_keys() {
        User first = user("a-" + UUID.randomUUID());
        User second = user("a-" + UUID.randomUUID()).toBuilder().email(first.email()).build();
        var left = accounts.createWithOwner(account(first), first);
        var right = accounts.createWithOwner(account(second), second);
        CompletableFuture.allOf(left, right).handle((ignored, error) -> null).join();

        Assertions.assertThat(left.isCompletedExceptionally()).isNotEqualTo(right.isCompletedExceptionally());
        User winner = left.isCompletedExceptionally() ? right.join() : left.join();
        User loser = first.equals(winner) ? second : first;
        Assertions.assertThat(accounts.get(winner.accountId()).join().orElseThrow().ownerId()).isEqualTo(winner.userId());
        Assertions.assertThat(users.get(winner.userId()).join()).contains(winner);
        Assertions.assertThat(accounts.get(loser.accountId()).join()).isEmpty();
        Assertions.assertThat(users.get(loser.userId()).join()).isEmpty();

        // An account conflict must not leave a user or email lock, either.
        User retry = loser.toBuilder().email(loser.userId() + "@retry.test").build();
        User collision = retry.toBuilder().accountId(winner.accountId()).build();
        Assertions.assertThatThrownBy(() -> accounts.createWithOwner(account(collision), collision).join())
                .hasCauseInstanceOf(TransactionCanceledException.class);
        Assertions.assertThat(users.get(retry.userId()).join()).isEmpty();
        Assertions.assertThat(accounts.createWithOwner(account(retry), retry).join()).isEqualTo(retry);
        Assertions.assertThat(accounts.get(winner.accountId()).join().orElseThrow().ownerId()).isEqualTo(winner.userId());
    }

    @Test
    void mismatched_registration_cannot_link_another_account_or_owner() {
        User owner = user("a-" + UUID.randomUUID());
        Account account = account(owner);
        Assertions.assertThatThrownBy(() -> accounts.createWithOwner(account, user(owner.accountId())))
                .isInstanceOf(IllegalArgumentException.class);
        Assertions.assertThatThrownBy(() -> accounts.createWithOwner(account, owner.toBuilder().accountId("other").build()))
                .isInstanceOf(IllegalArgumentException.class);
        Assertions.assertThat(accounts.get(owner.accountId()).join()).isEmpty();
        Assertions.assertThat(users.get(owner.userId()).join()).isEmpty();
    }

    private static Account account(User owner) {
        return Account.builder().accountId(owner.accountId()).ownerId(owner.userId())
                .name(owner.email()).status(Account.AccountStatus.ACTIVE).createdAt(Instant.now()).build();
    }

    private Fixture fixture() {
        String accountId = "a-" + UUID.randomUUID();
        User first = user(accountId);
        User second = user(accountId);
        User third = user(accountId);
        Account account = Account.builder().accountId(accountId).ownerId(first.userId())
                .name(accountId).status(Account.AccountStatus.ACTIVE).createdAt(Instant.now()).build();
        accounts.create(account).join();
        users.create(first).join();
        users.create(second).join();
        users.create(third).join();
        return new Fixture(account, first, second, third);
    }

    private static User user(String accountId) {
        String id = "u-" + UUID.randomUUID();
        return User.builder().userId(id).accountId(accountId).email(id + "@example.test").build();
    }

    private record Fixture(Account account, User first, User second, User third) { }
}
