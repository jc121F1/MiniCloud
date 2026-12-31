package jc121f1.services.volume;

import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.authorization.InstanceResourceType;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromN;
import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS;

/** Reference counts and storage reservations change atomically with their dependent rows. */
@Singleton
public final class AttachmentCatalog {
    static final long VOLUME_BYTES = 64L * 1024 * 1024;
    private static final long LIMIT = 8 * VOLUME_BYTES;
    private static final String CAPACITY = "capacityBytes";
    private static final String LOCAL = "mc://";
    private static final String TABLE = "MiniCloudAttachments";
    private final DynamoDbAsyncClient db;
    private final VolumeBackend volumes;
    private final AuthorizationService authorization;
    private final java.util.Set<String> provisioning = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private boolean initialized;

    public record Entry(String id, String phase, int attachments, Long capacityBytes) { }

    public record Storage(long limitBytes, long reservedBytes, long legacyVolumes) { }

    public enum Kind {
        SNAPSHOT("snap-", AttachmentAction.RECOVERY, null, InstanceResourceType.ACCOUNT),
        IMAGE("img-", AttachmentAction.RECOVERY, null, InstanceResourceType.ACCOUNT),
        VOLUME("vol-", AttachmentAction.MANAGE_VOLUMES, AttachmentAction.ATTACH_VOLUME, InstanceResourceType.VOLUME),
        NETWORK("n-", AttachmentAction.MANAGE_NETWORKS, AttachmentAction.JOIN_NETWORK, InstanceResourceType.NETWORK);

        private final String prefix;
        private final AttachmentAction manage;
        private final AttachmentAction attach;
        private final InstanceResourceType type;

        Kind(String prefix, AttachmentAction manage, AttachmentAction attach, InstanceResourceType type) {
            this.prefix = prefix;
            this.manage = manage;
            this.attach = attach;
            this.type = type;
        }
    }

    @Inject
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public AttachmentCatalog(DynamoDbAsyncClient db, VolumeBackend volumes, AuthorizationService authorization) {
        this.db = db;
        this.volumes = volumes;
        this.authorization = authorization;
    }

    private synchronized void initialize() {
        if (!initialized) {
            try {
                db.createTable(t -> t.tableName(TABLE).billingMode("PAY_PER_REQUEST")
                        .attributeDefinitions(a -> a.attributeName("tenant").attributeType("S"),
                                a -> a.attributeName("rid").attributeType("S"))
                        .keySchema(k -> k.attributeName("tenant").keyType("HASH"),
                                k -> k.attributeName("rid").keyType("RANGE"))).join();
            } catch (CompletionException error) {
                if (!(error.getCause() instanceof ResourceInUseException)) {
                    throw error;
                }
            }
            initialized = true;
        }
    }

    private static Map<String, AttributeValue> key(String account, String id) {
        return Map.of("tenant", fromS(account), "rid", fromS(id));
    }

    public void manage(AuthenticatedSession caller, Kind kind) {
        authorization.authorize(caller, kind.manage, ResourceReference.of(kind.manage.service(), caller.accountId(),
                InstanceResourceType.ACCOUNT, caller.accountId()));
    }

    public Storage storage(AuthenticatedSession caller) {
        var entries = list(caller, Kind.VOLUME);
        long legacy = entries.stream().filter(entry -> entry.capacityBytes() == null).count();
        var counter = read(caller.accountId(), "storage");
        long reserved = counter.isEmpty() ? 0 : Long.parseLong(counter.get("reservedBytes").n());
        return new Storage(LIMIT, reserved, legacy);
    }

    private Map<String, AttributeValue> read(String account, String id) {
        return db.getItem(g -> g.tableName(TABLE).consistentRead(true).key(key(account, id))).join().item();
    }

    // The counter is outside all resource prefixes. Resource and counter always commit together.
    private void allocate(String account, Map<String, AttributeValue> item, boolean reserve,
                          List<TransactWriteItem> related) {
        var change = TransactWriteItem.builder().update(u -> u.tableName(TABLE).key(key(account, "storage"))
                .conditionExpression(reserve ? "attribute_not_exists(rid) OR reservedBytes <= :bound"
                        : "reservedBytes >= :bound")
                .updateExpression("ADD reservedBytes :delta")
                .expressionAttributeValues(Map.of(":bound", fromN(Long.toString(reserve ? LIMIT - VOLUME_BYTES : VOLUME_BYTES)),
                        ":delta", fromN(Long.toString(reserve ? VOLUME_BYTES : -VOLUME_BYTES))))).build();
        var resource = reserve
                ? TransactWriteItem.builder().put(p -> p.tableName(TABLE).item(item)
                        .conditionExpression("attribute_not_exists(rid)")).build()
                : TransactWriteItem.builder().delete(d -> d.tableName(TABLE).key(item)
                        .conditionExpression("phase = :deleting AND capacityBytes = :size")
                        .expressionAttributeValues(Map.of(":deleting", fromS("DELETING"),
                                ":size", fromN(Long.toString(VOLUME_BYTES))))).build();
        var writes = new ArrayList<>(related);
        writes.add(resource);
        writes.add(change);
        transact(writes);
    }

    private void transact(List<TransactWriteItem> writes) {
        try {
            db.transactWriteItems(t -> t.transactItems(writes)).join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException) {
                throw new ConflictException("Storage quota exhausted or reservation changed. Check storage usage and retry");
            }
            throw failure;
        }
    }


    public static boolean custom(String image) {
        return image != null && image.startsWith(LOCAL);
    }

    public static String imageId(String image) {
        String id = image.substring(LOCAL.length());
        validate(Kind.IMAGE, id);
        return id;
    }

    public String imagePin(AuthenticatedSession caller, String id) {
        manage(caller, Kind.IMAGE);
        validate(Kind.IMAGE, id);
        initialize();
        volumes.requireRecoverySupport();
        var row = read(caller.accountId(), id);
        if (!fromS("AVAILABLE").equals(row.get("phase")) || !row.containsKey("capturePin")) {
            throw new ResourceNotFoundException("Image unavailable");
        }
        return row.get("capturePin").s();
    }

    // Reserve a unique destination and its request token before any Docker work. A pending
    // copy holds the source exclusively until publication or confirmed destination cleanup.
    public Entry derive(AuthenticatedSession caller, Kind target, String source, String token,
                        java.util.function.Supplier<Function<String, String>> prepare) {
        manage(caller, Kind.SNAPSHOT);
        if (target == Kind.NETWORK || token == null || !token.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new jc121f1.services.instance.exceptions.ValidationException("Supply a valid recovery request token");
        }
        volumes.requireRecoverySupport();
        initialize();
        String account = caller.accountId();
        String request = "request-" + token;
        var previous = read(account, request);
        if (!previous.isEmpty()) {
            String existing = previous.get("requestDestination").s();
            if (!existing.startsWith(target.prefix) || !fromS(source).equals(previous.get("origin"))) {
                throw new ConflictException("Recovery token already used for a different request");
            }
            var row = read(account, existing);
            if (!fromS("AVAILABLE").equals(row.get("phase"))) {
                throw new ConflictException("Recovery incomplete. Inspect and delete the unused reservation");
            }
            int refs = Integer.parseInt(row.get("refs").n());
            return new Entry(existing, refs == 0 ? "AVAILABLE" : "IN_USE", refs, VOLUME_BYTES);
        }
        if (storage(caller).legacyVolumes() != 0) {
            throw new ConflictException("Unbounded legacy volumes require migration");
        }
        var capture = target == Kind.IMAGE ? prepare.get() : null;
        String id = target.prefix + UUID.randomUUID();
        var item = new HashMap<>(key(account, id));
        item.put("refs", fromN("0"));
        item.put("phase", fromS("CREATING"));
        item.put(CAPACITY, fromN(Long.toString(VOLUME_BYTES)));
        item.put("requestKey", fromS(request));
        var marker = new HashMap<>(key(account, request));
        marker.put("requestDestination", fromS(id));
        marker.put("origin", fromS(source));
        var related = new ArrayList<TransactWriteItem>();
        related.add(TransactWriteItem.builder().put(p -> p.tableName(TABLE).item(marker)
                .conditionExpression("attribute_not_exists(rid)")).build());
        if (target != Kind.IMAGE) {
            validate(target == Kind.VOLUME ? Kind.SNAPSHOT : Kind.VOLUME, source);
            related.add(copyLock(account, source, true));
            item.put("copySource", fromS(source));
        }
        provisioning.add(id);
        try {
            allocate(account, item, true, related);
            var values = new HashMap<>(Map.of(":old", fromS("CREATING"), ":new", fromS("AVAILABLE")));
            var publish = new ArrayList<TransactWriteItem>();
            if (target == Kind.IMAGE) {
                values.put(":pin", fromS(capture.apply(id)));
            } else {
                volumes.create(id);
                volumes.copy(source, id);
                publish.add(copyLock(account, source, false));
            }
            publish.add(TransactWriteItem.builder().update(u -> u.tableName(TABLE).key(key(account, id))
                    .conditionExpression("phase = :old").expressionAttributeValues(values)
                    .updateExpression(target == Kind.IMAGE ? "SET phase = :new, capturePin = :pin"
                            : "SET phase = :new REMOVE copySource")).build());
            transact(publish);
            return new Entry(id, "AVAILABLE", 0, VOLUME_BYTES);
        } finally {
            provisioning.remove(id);
        }
    }

    private static TransactWriteItem copyLock(String account, String id, boolean acquire) {
        return TransactWriteItem.builder().update(u -> u.tableName(TABLE).key(key(account, id))
                .conditionExpression("phase = :ready AND refs = :old AND capacityBytes = :size")
                .updateExpression("SET refs = :new")
                .expressionAttributeValues(Map.of(":ready", fromS("AVAILABLE"), ":size", fromN(Long.toString(VOLUME_BYTES)),
                        ":old", fromN(acquire ? "0" : "1"), ":new", fromN(acquire ? "1" : "0")))).build();
    }

    public Entry create(AuthenticatedSession caller, Kind kind) {
        if (kind != Kind.VOLUME && kind != Kind.NETWORK) {
            throw new IllegalArgumentException("Use a recovery request");
        }
        manage(caller, kind);
        initialize();
        String id = kind.prefix + UUID.randomUUID();
        var item = new java.util.HashMap<>(key(caller.accountId(), id));
        item.put("refs", fromN("0"));
        item.put("phase", fromS("CREATING"));
        // The single controller distinguishes an in-flight provision from a stranded CREATING row.
        provisioning.add(id);
        try {
            if (kind == Kind.VOLUME) {
                volumes.requireCapacitySupport();
                if (storage(caller).legacyVolumes() != 0) {
                    throw new ConflictException("Unbounded legacy volumes require migration before allocation");
                }
                item.put(CAPACITY, fromN(Long.toString(VOLUME_BYTES)));
                allocate(caller.accountId(), item, true, List.of());
                volumes.create(id);
            } else {
                db.putItem(p -> p.tableName(TABLE).item(item).conditionExpression("attribute_not_exists(rid)")).join();
            }
            db.updateItem(u -> u.tableName(TABLE).key(key(caller.accountId(), id))
                    .conditionExpression("phase = :old").updateExpression("SET phase = :new")
                    .expressionAttributeValues(Map.of(":old", fromS("CREATING"), ":new", fromS("AVAILABLE")))).join();
            return new Entry(id, "AVAILABLE", 0, kind == Kind.VOLUME ? VOLUME_BYTES : null);
        } finally {
            provisioning.remove(id);
        }
    }

    public List<Entry> list(AuthenticatedSession caller, Kind kind) {
        manage(caller, kind);
        initialize();
        var entries = new java.util.ArrayList<Entry>();
        Map<String, AttributeValue> cursor = null;
        do {
            var start = cursor;
            var page = db.query(q -> q.tableName(TABLE).consistentRead(true).exclusiveStartKey(start)
                    .keyConditionExpression("tenant = :account AND begins_with(rid, :prefix)")
                    .expressionAttributeValues(Map.of(":account", fromS(caller.accountId()),
                            ":prefix", fromS(kind.prefix)))).join();
            for (var row : page.items()) {
                int count = Integer.parseInt(row.get("refs").n());
                entries.add(new Entry(row.get("rid").s(), count > 0 ? "IN_USE" : row.get("phase").s(), count,
                        row.containsKey(CAPACITY) ? Long.valueOf(row.get(CAPACITY).n()) : null));
            }
            cursor = page.lastEvaluatedKey();
        } while (!cursor.isEmpty());
        return List.copyOf(entries);
    }

    public void delete(AuthenticatedSession caller, Kind kind, String id) {
        delete(caller, kind, id, ignored -> {
            throw new ConflictException("Image backend unavailable");
        });
    }

    public void delete(AuthenticatedSession caller, Kind kind, String id, Consumer<String> deleteImage) {
        manage(caller, kind);
        validate(kind, id);
        initialize();
        if (provisioning.contains(id)) {
            throw new ConflictException("Creation still in progress");
        }
        var key = key(caller.accountId(), id);
        Map<String, AttributeValue> deleting;
        try {
            deleting = db.updateItem(u -> u.tableName(TABLE).key(key).returnValues("ALL_NEW")
                    .conditionExpression("refs = :zero").updateExpression("SET phase = :deleting")
                    .expressionAttributeValues(Map.of(":zero", fromN("0"), ":deleting", fromS("DELETING")))).join().attributes();
        } catch (CompletionException error) {
            if (error.getCause() instanceof ConditionalCheckFailedException) {
                throw new ConflictException("Resource unavailable or attached");
            }
            throw error;
        }
        if (kind != Kind.NETWORK) {
            if (kind == Kind.IMAGE) {
                deleteImage.accept(id);
            } else {
                volumes.delete(id);
            }
            if (deleting.containsKey(CAPACITY)) {
                var related = new ArrayList<TransactWriteItem>();
                if (deleting.containsKey("copySource")) {
                    related.add(copyLock(caller.accountId(), deleting.get("copySource").s(), false));
                }
                if (deleting.containsKey("requestKey")) {
                    related.add(TransactWriteItem.builder().delete(d -> d.tableName(TABLE)
                            .key(key(caller.accountId(), deleting.get("requestKey").s()))
                            .conditionExpression("requestDestination = :id")
                            .expressionAttributeValues(Map.of(":id", fromS(id)))).build());
                }
                allocate(caller.accountId(), key, false, related);
                return;
            }
        }
        db.deleteItem(d -> d.tableName(TABLE).key(key)).join();
    }

    private static void validate(Kind kind, String id) {
        if (id == null || !id.matches(kind.prefix + "[a-f0-9-]{36}")) {
            throw new ResourceNotFoundException("Unknown resource");
        }
    }

    public void authorizeUse(AuthenticatedSession caller, Kind kind, String id) {
        validate(kind, id);
        authorization.authorize(caller, kind.attach,
                ResourceReference.of(kind.attach.service(), caller.accountId(), kind.type, id));
        initialize();
        var row = db.getItem(g -> g.tableName(TABLE).consistentRead(true).key(key(caller.accountId(), id))).join().item();
        if (!fromS("AVAILABLE").equals(row.get("phase"))) {
            throw new ResourceNotFoundException("Resource unavailable");
        }
        if (kind == Kind.VOLUME) {
            volumes.requireCapacitySupport();
            if (!fromN(Long.toString(VOLUME_BYTES)).equals(row.get(CAPACITY))) {
                throw new ConflictException("Unbounded legacy volume requires migration");
            }
        }
        if (kind == Kind.VOLUME && !fromN("0").equals(row.get("refs"))) {
            throw new ConflictException("Volume already attached");
        }
    }

    public static TransactWriteItem change(String account, Kind kind, String id, boolean attach) {
        validate(kind, id);
        String condition = attach ? "phase = :available" : "phase = :available AND refs > :zero";
        var values = new java.util.HashMap<>(Map.of(":available", fromS("AVAILABLE"), ":delta", fromN(attach ? "1" : "-1")));
        if (attach && kind == Kind.VOLUME) {
            condition += " AND refs = :zero";
        }
        if (!attach || kind == Kind.VOLUME) {
            values.put(":zero", fromN("0"));
        }
        String check = condition;
        return TransactWriteItem.builder().update(u -> u.tableName(TABLE).key(key(account, id))
                .conditionExpression(check).updateExpression("ADD refs :delta").expressionAttributeValues(values)).build();
    }
}
