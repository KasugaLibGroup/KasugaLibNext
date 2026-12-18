package cn.kycraft.lattice.core.vfs;

/**
 * Conflict resolution policy for {@link cn.kycraft.lattice.core.vfs.backend.CompositeVfs}.
 */
public enum VfsConflictPolicy {
    FIRST_WINS,
    LAST_WINS,
    THROW_ON_CONFLICT
}
