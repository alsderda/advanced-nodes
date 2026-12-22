package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' Crafting Core block entity: a slot for the
 * input cards its running jobs are on, see
 * {@link alsderda.advancednodes.policy.CardClaims.OfCpu}.
 */
public interface CardClaimsHolder {
    Object getAdvancedNodesCardClaims();

    void setAdvancedNodesCardClaims(Object claims);
}
