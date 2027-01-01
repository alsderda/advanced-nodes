package alsderda.advancednodes.bridge;

/**
 * Added by Advanced Nodes' Mixin to Nodeworks' machine bank, which asks each machine for its room only once.
 * Machines with a transfer rate only show what they take at once, and have more room after an insert.
 */
public interface RoomRecheck {
    /** Asks the machines that took all they showed room for again. False when none has more. */
    boolean advancedNodesRecheckRoom();
}
