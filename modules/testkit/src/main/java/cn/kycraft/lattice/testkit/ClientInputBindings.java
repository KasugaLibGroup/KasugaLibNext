package cn.kycraft.lattice.testkit;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/** Resolves logical translation keys against the live client mapping table. */
final class ClientInputBindings {
    private ClientInputBindings() {}

    static String name(LogicalKey key) {
        return switch (key) {
            case FORWARD -> "key.forward";
            case BACK -> "key.back";
            case LEFT -> "key.left";
            case RIGHT -> "key.right";
            case JUMP -> "key.jump";
            case SNEAK -> "key.sneak";
            case SPRINT -> "key.sprint";
            case ATTACK -> "key.attack";
            case USE -> "key.use";
            case PICK_BLOCK -> "key.pickItem";
            case DROP -> "key.drop";
            case INVENTORY -> "key.inventory";
            case SWAP_OFFHAND -> "key.swapOffhand";
            case HOTBAR_1 -> "key.hotbar.1";
            case HOTBAR_2 -> "key.hotbar.2";
            case HOTBAR_3 -> "key.hotbar.3";
            case HOTBAR_4 -> "key.hotbar.4";
            case HOTBAR_5 -> "key.hotbar.5";
            case HOTBAR_6 -> "key.hotbar.6";
            case HOTBAR_7 -> "key.hotbar.7";
            case HOTBAR_8 -> "key.hotbar.8";
            case HOTBAR_9 -> "key.hotbar.9";
        };
    }

    static <T> T resolve(Iterable<T> mappings, String logicalName, Function<? super T, String> nameOf) {
        for (T mapping : mappings) if (nameOf.apply(mapping).equals(logicalName)) return mapping;
        throw new TestFailure("UNKNOWN_BINDING: no KeyMapping named " + logicalName);
    }

    static void press(Runnable setDown, Runnable click) {
        setDown.run();
        click.run();
    }

    static void holdTick(AtomicBoolean firstTick, Runnable setDown, Runnable click) {
        setDown.run();
        if (firstTick.compareAndSet(true, false)) click.run();
    }

    static <T> void release(Iterable<T> mappings, Set<String> heldNames, Function<? super T, String> nameOf, Consumer<? super T> release) {
        for (String name : List.copyOf(heldNames)) {
            try { release.accept(resolve(mappings, name, nameOf)); }
            catch (TestFailure removedBinding) { /* The mapping is already unavailable; forget the stale logical hold. */ }
            finally { heldNames.remove(name); }
        }
    }
}
