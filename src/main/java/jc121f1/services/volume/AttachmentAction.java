package jc121f1.services.volume;

import jc121f1.model.authz.ActionDefinition;
import jc121f1.model.authz.ServiceId;
import jc121f1.services.instance.authorization.InstanceResourceType;

import java.util.Set;

/** Existing instance:* grants must not acquire network or storage administration. */
public enum AttachmentAction implements ActionDefinition {
    RECOVERY(ServiceId.STORAGE, "ManageRecovery", InstanceResourceType.ACCOUNT),
    MANAGE_VOLUMES(ServiceId.STORAGE, "ManageVolumes", InstanceResourceType.ACCOUNT),
    ATTACH_VOLUME(ServiceId.STORAGE, "AttachVolume", InstanceResourceType.VOLUME),
    REPLACE(ServiceId.NETWORK, "ReplaceEndpoint", InstanceResourceType.ACCOUNT),
    MANAGE_NETWORKS(ServiceId.NETWORK, "ManageNetworks", InstanceResourceType.ACCOUNT),
    JOIN_NETWORK(ServiceId.NETWORK, "JoinNetwork", InstanceResourceType.NETWORK);

    private final ServiceId service;
    private final String operation;
    private final InstanceResourceType type;

    AttachmentAction(ServiceId service, String operation, InstanceResourceType type) {
        this.service = service;
        this.operation = operation;
        this.type = type;
    }

    @Override
    public ServiceId service() {
        return service;
    }

    @Override
    public String operation() {
        return operation;
    }

    @Override
    public Set<InstanceResourceType> resourceTypes() {
        return Set.of(type);
    }
}
