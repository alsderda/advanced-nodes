package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' Network Controller block entity: whether its
 * network sends crafts to the smallest CPU first, see {@link alsderda.advancednodes.policy.CpuOrder}.
 */
public interface CpuOrderHolder {
    boolean advancedNodesSmallestCpuFirst();

    void advancedNodesSetSmallestCpuFirst(boolean on);
}
