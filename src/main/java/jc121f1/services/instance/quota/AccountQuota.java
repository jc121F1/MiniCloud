package jc121f1.services.instance.quota;

import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.dao.Instance;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;

import java.util.Map;

import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromN;
import static software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS;

/**
 * Pure transaction fragments for the single-region instance store. The caller supplies a trusted
 * account and resolved launch size. Include the revision-guarded instance write in the same transaction.
 * Existing accounts need an inventory before admission. A new account starts on first create.
 */
public record AccountQuota(long instances, long cpu, long memoryMiB) {
    public AccountQuota {
        if (instances < 0 || cpu < 0 || memoryMiB < 0) {
            throw new IllegalArgumentException("Invalid quota or usage");
        }
    }

    public static Map<String, AttributeValue> key(String account) {
        if (account == null || account.isBlank()) {
            throw new IllegalArgumentException("Missing account");
        }
        return Map.of("id", fromS("__unique_lock__#quota#" + account));
    }

    public static AccountQuota usage(Map<String, AttributeValue> item) {
        return new AccountQuota(Long.parseLong(item.get("activeCount").n()), Long.parseLong(item.get("activeCpu").n()),
                Long.parseLong(item.get("activeMiB").n()));
    }

    private static AttributeValue number(long amount) {
        return fromN(Long.toString(amount));
    }

    public TransactWriteItem initialize(String table, String account) {
        var row = new java.util.HashMap<>(key(account));
        row.put("activeCount", number(instances));
        row.put("activeCpu", number(cpu));
        row.put("activeMiB", number(memoryMiB));
        return TransactWriteItem.builder().put(put -> put.tableName(table)
                .conditionExpression("attribute_not_exists(id)").item(row)).build();
    }

    public static boolean active(Instance row) {
        return row.state() != InstanceState.STOPPED && !Boolean.TRUE.equals(row.quotaIdle());
    }

    public AccountQuota add(Instance row) {
        return new AccountQuota(instances + 1, cpu + (active(row) ? row.cpu() : 0),
                memoryMiB + (active(row) ? row.memory() : 0));
    }

    /** An absent counter is valid only on the first create after startup inventory. */
    public TransactWriteItem change(String table, String account, int count, int cores, int mib, boolean reserve) {
        if (cores < 0 || mib < 0 || count < 0 || count > 1) {
            throw new IllegalArgumentException("Invalid quota delta");
        }
        long sign = reserve ? 1 : -1;
        var values = Map.of(":dn", number(sign * count), ":dc", number(sign * cores),
                ":dm", number(sign * mib), ":n", number(reserve ? instances - count : count),
                ":c", number(reserve ? cpu - cores : cores), ":m", number(reserve ? memoryMiB - mib : mib));
        String bounds = reserve
                ? "activeCount <= :n AND activeCpu <= :c AND activeMiB <= :m"
                : "activeCount >= :n AND activeCpu >= :c AND activeMiB >= :m";
        String condition = reserve && count == 1 && instances >= 1 && cores <= cpu && mib <= memoryMiB
                ? "attribute_not_exists(id) OR (" + bounds + ")" : bounds;
        return TransactWriteItem.builder().update(request -> request.tableName(table).key(key(account))
                .conditionExpression(condition).expressionAttributeValues(values)
                .updateExpression("ADD activeCount :dn, activeCpu :dc, activeMiB :dm")).build();
    }
}
