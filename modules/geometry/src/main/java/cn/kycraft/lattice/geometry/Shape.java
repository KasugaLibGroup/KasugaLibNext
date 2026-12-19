package cn.kycraft.lattice.geometry;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * An immutable regularized axis-aligned solid.
 *
 * <p>The boxes are the actual result, are non-overlapping, and preserve holes and disconnected
 * components. The total bounds are available separately for broad-phase use.</p>
 */
public final class Shape {
    private static final Shape EMPTY = new Shape(List.of(), Bounds.empty(), List.of(), 0);

    private final List<Box> boxes;
    private final Bounds bounds;
    private final List<BoundaryEdge> boundaryEdges;
    private final int depth;

    private Shape(List<Box> boxes, Bounds bounds, List<BoundaryEdge> boundaryEdges, int depth) {
        this.boxes = boxes;
        this.bounds = bounds;
        this.boundaryEdges = boundaryEdges;
        this.depth = depth;
    }

    /**
     * @return the empty depth-zero solid
     */
    public static Shape empty() {
        return EMPTY;
    }

    /**
     * Normalizes block-unit boxes using the standard budget.
     *
     * @param boxes input solids; an empty array is allowed
     * @return a depth-zero union, with overlapping volume counted only once
     * @throws GeometryBudgetException if normalization exceeds the standard budget
     */
    public static Shape of(Box... boxes) {
        return of(List.of(boxes), GeometryBudget.standard());
    }

    /**
     * Normalizes block-unit boxes using the standard budget.
     *
     * @param boxes input solids; an empty collection is allowed
     * @return a depth-zero union, with overlapping volume counted only once
     * @throws GeometryBudgetException if normalization exceeds the standard budget
     */
    public static Shape of(Collection<Box> boxes) {
        return of(boxes, GeometryBudget.standard());
    }

    /**
     * Normalizes the union of the input boxes into a depth-zero solid. Positive-volume overlaps are
     * represented once; gaps and disconnected components remain.
     *
     * @param boxes input solids in block units; may be empty
     * @param budget limits for normalization and result construction
     * @return the normalized shape, empty when no boxes were supplied
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public static Shape of(Collection<Box> boxes, GeometryBudget budget) {
        Objects.requireNonNull(boxes, "boxes");
        Objects.requireNonNull(budget, "budget");
        return Csg.normalize(boxes, 0, budget);
    }

    /**
     * Combines this solid with the operands under the standard budget.
     *
     * @param others additional solids
     * @return this shape if no operands are supplied, or the regularized union
     * @throws GeometryBudgetException if the standard budget is exceeded
     */
    public Shape union(Shape... others) {
        return union(GeometryBudget.standard(), others);
    }

    /**
     * Combines occupied volume and adds one level above the deepest operand.
     *
     * @param budget limits on evaluation and output
     * @param others additional solids; none leaves this shape unchanged without evaluating it
     * @return the regularized union, or this shape for a no-op
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public Shape union(GeometryBudget budget, Shape... others) {
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(others, "others");
        if (others.length == 0) {
            return this;
        }
        if (others.length == Integer.MAX_VALUE) {
            throw new GeometryException("too many union operands");
        }
        Shape[] operands = new Shape[others.length + 1];
        operands[0] = this;
        System.arraycopy(others, 0, operands, 1, others.length);
        return union(List.of(operands), budget);
    }

    /**
     * Combines occupied volume using the standard budget.
     *
     * @param shapes operands; an empty collection yields the empty shape
     * @return the regularized union
     * @throws GeometryBudgetException if the standard budget is exceeded
     */
    public static Shape union(Collection<? extends Shape> shapes) {
        return union(shapes, GeometryBudget.standard());
    }

    /**
     * Combines occupied volume. An empty operand collection yields an empty shape; a nonempty
     * collection adds one Boolean-operation level to the deepest operand.
     *
     * @param shapes operands to combine
     * @param budget limits for evaluating the union
     * @return the regularized union
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public static Shape union(Collection<? extends Shape> shapes, GeometryBudget budget) {
        Objects.requireNonNull(shapes, "shapes");
        Objects.requireNonNull(budget, "budget");
        List<Shape> operands = List.copyOf(shapes);
        if (operands.isEmpty()) {
            return EMPTY;
        }
        int depth = nextDepth(operands, budget);
        return Csg.union(operands, depth, budget);
    }

    /**
     * Intersects this solid with each operand under the standard budget.
     *
     * @param others additional solids
     * @return this shape if no operands are supplied, or the common volume
     * @throws GeometryBudgetException if the standard budget is exceeded
     */
    public Shape intersection(Shape... others) {
        return intersection(GeometryBudget.standard(), others);
    }

    /**
     * Keeps the common volume, not contacts of zero volume.
     *
     * @param budget limits on evaluation and output
     * @param others additional solids; none leaves this shape unchanged without evaluating it
     * @return the regularized intersection, or this shape for a no-op
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public Shape intersection(GeometryBudget budget, Shape... others) {
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(others, "others");
        if (others.length == 0) {
            return this;
        }
        if (others.length == Integer.MAX_VALUE) {
            throw new GeometryException("too many intersection operands");
        }
        Shape[] operands = new Shape[others.length + 1];
        operands[0] = this;
        System.arraycopy(others, 0, operands, 1, others.length);
        return intersection(List.of(operands), budget);
    }

    /**
     * Keeps the common volume under the standard budget.
     *
     * @param shapes nonempty collection of solids
     * @return the regularized intersection, possibly empty
     * @throws GeometryException if no operands are supplied
     * @throws GeometryBudgetException if the standard budget is exceeded
     */
    public static Shape intersection(Collection<? extends Shape> shapes) {
        return intersection(shapes, GeometryBudget.standard());
    }

    /**
     * Keeps only the volume common to every operand. Contact only at a face, edge or point does not
     * produce a solid. Unlike union, this operation needs at least one operand.
     *
     * @param shapes nonempty collection of operands
     * @param budget limits for evaluating the intersection
     * @return the regularized intersection, possibly empty
     * @throws GeometryException if no operands are supplied
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public static Shape intersection(Collection<? extends Shape> shapes, GeometryBudget budget) {
        Objects.requireNonNull(shapes, "shapes");
        Objects.requireNonNull(budget, "budget");
        List<Shape> operands = List.copyOf(shapes);
        if (operands.isEmpty()) {
            throw new GeometryException("intersection requires at least one operand");
        }
        int depth = nextDepth(operands, budget);
        return Csg.intersection(operands, depth, budget);
    }

    /**
     * Applies {@code ((this - subtrahends[0]) - subtrahends[1]) ...}.
     */
    public Shape difference(Shape... subtrahends) {
        return difference(GeometryBudget.standard(), subtrahends);
    }

    /**
     * Subtracts the operands in order and adds one level above the deepest operand.
     *
     * @param budget limits on evaluation and output
     * @param subtrahends solids to remove; none leaves this shape unchanged without evaluating it
     * @return the remaining regularized volume, or this shape for a no-op
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public Shape difference(GeometryBudget budget, Shape... subtrahends) {
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(subtrahends, "subtrahends");
        if (subtrahends.length == 0) {
            return this;
        }
        int depth = nextDepth(this, subtrahends, budget);
        return Csg.difference(this, List.of(subtrahends), depth, budget);
    }

    /**
     * Transforms and normalizes this solid using the standard budget, without increasing depth.
     *
     * @param transform scale, Y rotation and translation
     * @return the transformed shape, or this shape if it is empty
     * @throws GeometryException if the transform produces a degenerate or out-of-range box
     * @throws GeometryBudgetException if the standard budget is exceeded
     */
    public Shape transform(Transform transform) {
        return transform(transform, GeometryBudget.standard());
    }

    /**
     * Transforms and normalizes the boxes without increasing operation depth. The existing depth is
     * checked against the budget even when the shape is empty.
     *
     * @param transform scale, Y rotation and translation
     * @param budget limits for checking depth and normalizing the result
     * @return a transformed shape or this shape if it is empty
     * @throws GeometryException if the transform produces a degenerate or out-of-range box
     * @throws GeometryBudgetException if a configured limit is exceeded
     */
    public Shape transform(Transform transform, GeometryBudget budget) {
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(budget, "budget");
        budget.checkDepth(depth);
        if (isEmpty()) {
            return this;
        }
        List<Box> transformed = new java.util.ArrayList<>(boxes.size());
        for (Box box : boxes) {
            transformed.add(transform.apply(box));
        }
        return Csg.normalize(transformed, depth, budget);
    }

    /**
     * @return the immutable list of non-overlapping boxes in block units, empty for an empty solid
     */
    public List<Box> boxes() {
        return boxes;
    }

    /** Total extent only; this does not describe holes or disconnected regions. */
    public Bounds bounds() {
        return bounds;
    }

    /** Final exterior and hole edges, with coplanar internal seams merged away. */
    public List<BoundaryEdge> boundaryEdges() {
        return boundaryEdges;
    }

    /**
     * @return whether this solid contains no nonzero volume
     */
    public boolean isEmpty() {
        return boxes.isEmpty();
    }

    /**
     * @return operation nesting depth; leaf shapes start at zero
     */
    public int depth() {
        return depth;
    }

    /**
     * @return the sum of the non-overlapping box volumes in cubic blocks
     */
    public double volume() {
        double volume = 0.0;
        for (Box box : boxes) {
            volume += box.volume();
        }
        return volume;
    }

    /** Closed-boundary membership. A point on an exterior or hole face is contained. */
    public boolean contains(float x, float y, float z) {
        for (Box box : boxes) {
            if (box.contains(x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests membership using the closed boundaries of the solid, including hole faces.
     *
     * @param point point in block-local coordinates
     * @return whether the point belongs to the solid
     * @throws NullPointerException if the point is null
     */
    public boolean contains(Point point) {
        Objects.requireNonNull(point, "point");
        return contains(point.x(), point.y(), point.z());
    }

    static Shape ofNormalized(List<Box> boxes, Bounds bounds, List<BoundaryEdge> edges, int depth) {
        if (boxes.isEmpty()) {
            return depth == 0 ? EMPTY : new Shape(List.of(), Bounds.empty(), List.of(), depth);
        }
        return new Shape(List.copyOf(boxes), bounds, List.copyOf(edges), depth);
    }

    static Shape emptyAtDepth(int depth) {
        return depth == 0 ? EMPTY : new Shape(List.of(), Bounds.empty(), List.of(), depth);
    }

    private static int nextDepth(List<? extends Shape> shapes, GeometryBudget budget) {
        int maximum = 0;
        for (Shape shape : shapes) {
            Objects.requireNonNull(shape, "shape");
            maximum = Math.max(maximum, shape.depth);
        }
        if (maximum == Integer.MAX_VALUE) {
            throw new GeometryException("shape operation depth overflowed");
        }
        int depth = maximum + 1;
        budget.checkDepth(depth);
        return depth;
    }

    private static int nextDepth(Shape first, Shape[] rest, GeometryBudget budget) {
        int maximum = Objects.requireNonNull(first, "first").depth;
        for (Shape shape : rest) {
            maximum = Math.max(maximum, Objects.requireNonNull(shape, "subtrahend").depth);
        }
        if (maximum == Integer.MAX_VALUE) {
            throw new GeometryException("shape operation depth overflowed");
        }
        int depth = maximum + 1;
        budget.checkDepth(depth);
        return depth;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof Shape shape)) return false;
        return boxes.equals(shape.boxes);
    }

    @Override
    public int hashCode() {
        return boxes.hashCode();
    }

    @Override
    public String toString() {
        return "Shape[boxes=" + boxes + ", depth=" + depth + ']';
    }
}
