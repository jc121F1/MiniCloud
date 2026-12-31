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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromN;
import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS;

/** Attachment counts change only in the transaction inserting or deleting the instance row. */
@Singleton
public final class AttachmentCatalog {
    static final long VOLUME_BYTES = 64L * 1024 * 1024;
    private static final long LIMIT = 8 * VOLUME_BYTES;
    private static final String CAPACITY = "capacityBytes";
    private static final String TABLE = "MiniCloudAttachments";
    private final DynamoDbAsyncClient db;
    private final VolumeBackend volumes;
    private final AuthorizationService authorization;
    private final java.util.Set<String> provisioning = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private boolean initialized;

    public record Entry(String id, String phase, int attachments, Long capacityBytes) { }

    public record Storage(long limitBytes, long reservedBytes, long legacyVolumes) { }

    public enum Kind {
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
        long reserved = entries.stream().filter(entry -> entry.capacityBytes() != null)
                .mapToLong(Entry::capacityBytes).sum();
        return new Storage(LIMIT, reserved, legacy);
    }

    // The counter is outside both resource prefixes. Resource and counter always commit together.
    private void allocate(String account, Map<String, AttributeValue> item, boolean reserve) {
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
        try {
            db.transactWriteItems(t -> t.transactItems(resource, change)).join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException) {
                throw new ConflictException("Storage quota exhausted or reservation changed. Check storage usage and retry");
            }
            throw failure;
        }
    }

    public Entry create(AuthenticatedSession caller, Kind kind) {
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
                allocate(caller.accountId(), item, true);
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
        if (kind == Kind.VOLUME) {
            volumes.delete(id);
            if (deleting.containsKey(CAPACITY)) {
                allocate(caller.accountId(), key, false);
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
