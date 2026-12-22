package alsderda.advancednodes.bridge;

/** On every CPU operation. Only pulls use it. */
public interface EarlyPull {
    /** Its items are in the CPU already. */
    boolean getAdvancedNodesCollected();

    void setAdvancedNodesCollected(boolean collected);
}
