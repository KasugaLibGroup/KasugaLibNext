/**
 * Immutable block-local solids and constructive solid geometry.
 *
 * <p>Use boxes to describe solid input, then build a shape to normalize overlapping boxes
 * before combining, intersecting or subtracting shapes. Coordinates are in blocks unless a
 * factory explicitly accepts authoring pixels (16 pixels per block). Bounds are only an
 * envelope; use shape membership to account for cavities and gaps.</p>
 *
 * <p>Set a {@link cn.kycraft.lattice.geometry.GeometryBudget} when evaluating externally
 * authored geometry. Exceeding a limit throws
 * {@link cn.kycraft.lattice.geometry.GeometryBudgetException}; no partial solid is returned.</p>
 */
package cn.kycraft.lattice.geometry;
