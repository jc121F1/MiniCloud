package jc121f1.mc039;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.InspectContainerCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.ListContainersCmd;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.exception.NotFoundException;
import jc121f1.model.authz.ActionDescriptor;
import jc121f1.services.authz.AuthorizationRules;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.network.PrivateNetworks;
import jc121f1.services.volume.AttachmentAction;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;


class ReplacementTest {
    private static final String PREFIX = "minicloud.private.";
    private final DockerClient docker = Mockito.mock(DockerClient.class);
    private final PrivateNetworks networks = new PrivateNetworks(docker);
    private final Map<String, InspectContainerResponse> inventory = new HashMap<>();

    ReplacementTest() {
        Mockito.when(docker.inspectContainerCmd(Mockito.anyString())).thenAnswer(call -> {
            String name = call.getArgument(0);
            var command = Mockito.mock(InspectContainerCmd.class);
            Mockito.when(command.exec()).thenAnswer(ignored -> {
                if (!inventory.containsKey(name)) {
                    throw new NotFoundException(name);
                }
                return inventory.get(name);
            });
            return command;
        });
        var list = Mockito.mock(ListContainersCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(docker.listContainersCmd()).thenReturn(list);
        Mockito.when(list.exec()).thenReturn(List.of());
        Mockito.when(docker.removeContainerCmd(Mockito.anyString())).thenAnswer(call -> {
            String id = call.getArgument(0);
            var command = Mockito.mock(RemoveContainerCmd.class, Mockito.RETURNS_SELF);
            Mockito.doAnswer(ignored -> {
                inventory.remove(id);
                return null;
            }).when(command).exec();
            return command;
        });
    }

    private String grant(boolean held, String client) throws NoSuchAlgorithmException {
        var hash = MessageDigest.getInstance("SHA-256").digest("n-a/i-client/i-old/8080".getBytes(StandardCharsets.UTF_8));
        String name = (held ? "mc-held-" : "mc-rule-") + HexFormat.of().formatHex(hash, 0, 20);
        var relay = Mockito.mock(InspectContainerResponse.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(relay.getId()).thenReturn(name);
        Mockito.when(relay.getName()).thenReturn("/" + name);
        Mockito.when(relay.getState().getRunning()).thenReturn(!held);
        var labels = new HashMap<>(Map.of(PREFIX + "network", "n-a", PREFIX + "source", client,
                PREFIX + "target", held ? "i-old" : "i-new", PREFIX + "port", "8080"));
        if (!held) {
            labels.put(PREFIX + "origin", "i-old");
            labels.put(PREFIX + "previous", "i-old");
        }
        Mockito.when(relay.getConfig().getLabels()).thenReturn(labels);
        inventory.put(name, relay);
        return name;
    }

    @Test
    void ownerOnlyEvenForWildcardOrWorkload() {
        var rules = new AuthorizationRules();
        var action = ActionDescriptor.from(AttachmentAction.REPLACE);
        Assertions.assertTrue(rules.ownerOnly(action));
        Assertions.assertFalse(rules.credentialAllowed(action));
        Assertions.assertFalse(rules.ownerOnly(ActionDescriptor.from(AttachmentAction.MANAGE_NETWORKS)));
    }

    @Test
    void noImplicitGrantAndNoMutationOnMembershipFailure() throws Exception {
        Assertions.assertThrows(ConflictException.class, () -> replace(() -> { }));
        String parked = grant(true, "i-client");
        Assertions.assertThrows(ConflictException.class, () -> replace(() -> {
            throw new ConflictException("still exists");
        }));
        Assertions.assertTrue(inventory.containsKey(parked));
        Mockito.verify(docker, Mockito.never()).createContainerCmd(Mockito.anyString());
    }

    private void replace(Runnable verify) {
        networks.replace("n-a", "i-client", "i-old", 8080, "i-new", verify);
    }

    @Test
    void replaySuspensionAndCancelAfterRestart() throws Exception {
        String ticket = grant(true, "i-client");
        Assertions.assertEquals(ticket.replace("mc-held-", "mc-rule-"),
                networks.suspend("n-a", "i-client", "i-old", 8080));
        var resumed = new PrivateNetworks(docker);
        resumed.cancel("n-a", "i-client", "i-old", 8080);
        resumed.cancel("n-a", "i-client", "i-old", 8080);
        Assertions.assertTrue(inventory.isEmpty());
        Assertions.assertThrows(ConflictException.class, () -> replace(() -> { }));
    }

    @Test
    void cancelAfterInterruptedCommitRemovesBothReceipts() throws Exception {
        grant(true, "i-client");
        grant(false, "i-client");
        networks.cancel("n-a", "i-client", "i-old", 8080);
        Assertions.assertTrue(inventory.isEmpty());
        Assertions.assertThrows(ConflictException.class, () -> replace(() -> { }));
    }

    @Test
    void mismatchedLabelsCannotBeTransferredOrRemoved() throws Exception {
        String ticket = grant(true, "i-other");
        Assertions.assertThrows(IllegalStateException.class, () -> replace(() -> { }));
        Assertions.assertThrows(IllegalStateException.class, () -> networks.cancel("n-a", "i-client", "i-old", 8080));
        Assertions.assertTrue(inventory.containsKey(ticket));
    }
}
