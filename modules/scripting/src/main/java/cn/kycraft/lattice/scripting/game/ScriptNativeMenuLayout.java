package cn.kycraft.lattice.scripting.game;

import java.util.ArrayList;
import java.util.List;

record ScriptNativeMenuLayout(int width, int height, List<Cell> cells) {
    private static final int PADDING = 8;
    private static final int GAP = 4;
    static final int SLOT_SIZE = 18;
    static final int CONTROL_TOP = 12;

    record Cell(ScriptMenuDefinition.Node node, int x, int y, int width, int height) {
        Cell offset(int dx, int dy) {
            if (node instanceof ScriptMenuDefinition.ItemSlot slot && slot.positioned()) return this;
            return new Cell(node, x + dx, y + dy, width, height);
        }
    }

    static ScriptNativeMenuLayout of(ScriptMenuDefinition definition) {
        int header = definition.title().isEmpty() ? PADDING : 22;
        ScriptNativeMenuLayout content = group(definition.children(), false, definition.width() - 2 * PADDING);
        List<Cell> cells = new ArrayList<>();
        int bottom = header + content.height();
        for (Cell cell : content.cells()) {
            Cell placed = cell.offset(PADDING, header);
            cells.add(placed);
            bottom = Math.max(bottom, placed.y() + placed.height());
        }
        return new ScriptNativeMenuLayout(definition.width(), bottom + PADDING, List.copyOf(cells));
    }

    private static ScriptNativeMenuLayout group(List<ScriptMenuDefinition.Node> nodes, boolean row, int available) {
        List<Cell> cells = new ArrayList<>();
        int width = 0;
        int x = 0;
        int y = 0;
        int lineHeight = 0;
        for (ScriptMenuDefinition.Node node : nodes) {
            ScriptNativeMenuLayout child = node(node, available);
            if (child.width() == 0 && child.height() == 0) {
                cells.addAll(child.cells());
                continue;
            }
            if (lineHeight > 0 && (!row || x + child.width() > available)) {
                y += lineHeight + GAP;
                x = 0;
                lineHeight = 0;
            }
            for (Cell cell : child.cells()) cells.add(cell.offset(x, y));
            width = Math.max(width, x + child.width());
            lineHeight = Math.max(lineHeight, child.height());
            x += child.width() + GAP;
        }
        return new ScriptNativeMenuLayout(width, y + lineHeight, cells);
    }

    private static ScriptNativeMenuLayout node(ScriptMenuDefinition.Node node, int available) {
        if (node instanceof ScriptMenuDefinition.Group group) return group(group.children(), group.row(), available);
        return switch (node) {
            case ScriptMenuDefinition.Text label -> cell(node, Math.min(available, 6 + label.text().length() * 8), 10);
            case ScriptMenuDefinition.Button button -> cell(node, Math.min(available, 12 + button.label().length() * 8), 20);
            case ScriptMenuDefinition.ItemSlot slot -> slot.positioned()
                    ? new ScriptNativeMenuLayout(0, 0, List.of(new Cell(node, slot.x(), slot.y(), SLOT_SIZE, SLOT_SIZE)))
                    : cell(node, SLOT_SIZE, SLOT_SIZE);
            case ScriptMenuDefinition.Progress progress -> cell(node, Math.min(available, progress.width()), progress.height());
            case ScriptMenuDefinition.Control control -> cell(node, Math.min(available, control.width()), CONTROL_TOP + 20);
            case ScriptMenuDefinition.Image image -> cell(node, Math.min(available, image.width()), image.height());
            case ScriptMenuDefinition.ItemIcon item -> cell(node, Math.min(available, item.width()), item.height());
            case ScriptMenuDefinition.Spacer spacer -> cell(node, Math.min(available, spacer.width()), spacer.height());
            case ScriptMenuDefinition.Composition ignored -> throw new IllegalArgumentException("Compose requires LDLib");
            case ScriptMenuDefinition.Group ignored -> throw new AssertionError("Groups are laid out recursively");
        };
    }

    private static ScriptNativeMenuLayout cell(ScriptMenuDefinition.Node node, int width, int height) {
        return new ScriptNativeMenuLayout(width, height, List.of(new Cell(node, 0, 0, width, height)));
    }
}
