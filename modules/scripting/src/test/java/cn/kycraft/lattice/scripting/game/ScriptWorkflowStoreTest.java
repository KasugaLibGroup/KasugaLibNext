package cn.kycraft.lattice.scripting.game;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ScriptWorkflowStoreTest {
    private static final String OWNER = "test_package";
    private static final int CAPACITY = 256;

    @TempDir
    Path directory;

    @Test
    void finishedWorkflowsFreeSlotsAcrossSaveAndReload() throws IOException {
        ScriptWorldData.Store store = new ScriptWorldData.Store();
        long firstActive = 0;
        for (int i = 0; i < CAPACITY; i++) {
            String id = "order_" + i;
            assertTrue(store.transitionWorkflow(OWNER, id, 0, stage("prepare")));
            long active = store.workflow(OWNER, id).getLong("revision");
            if (i == 0) firstActive = active;
            assertTrue(store.finishWorkflow(OWNER, id, active));
        }

        store = reload(store);
        CompoundTag firstFinished = store.workflow(OWNER, "order_0");
        assertEquals(-1, firstFinished.getLong("due"));
        long firstCompletion = firstFinished.getLong("revision");
        long latestCompletion = store.workflow(OWNER, "order_255").getLong("revision");
        assertTrue(store.transitionWorkflow(OWNER, "order_256", 0, stage("prepare")));
        long nextActive = store.workflow(OWNER, "order_256").getLong("revision");
        assertTrue(nextActive > latestCompletion);
        assertTrue(store.finishWorkflow(OWNER, "order_256", nextActive));

        store = reload(store);
        assertTrue(store.workflow(OWNER, "order_0").isEmpty());
        assertEquals(-1, store.workflow(OWNER, "order_1").getLong("due"));
        assertTrue(store.transitionWorkflow(OWNER, "order_0", 0, stage("new_task")));
        long recreated = store.workflow(OWNER, "order_0").getLong("revision");
        assertTrue(recreated > nextActive);
        assertFalse(store.finishWorkflow(OWNER, "order_0", firstActive));
        assertFalse(store.transitionWorkflow(OWNER, "order_0", firstCompletion, stage("obsolete")));
        assertEquals("new_task", store.workflow(OWNER, "order_0").getString("stage"));
        assertTrue(store.finishWorkflow(OWNER, "order_0", recreated));
    }

    @Test
    void onlyActivatingARecordConsumesAFreeSlot() {
        ScriptWorldData.Store store = new ScriptWorldData.Store();
        assertTrue(store.transitionWorkflow(OWNER, "finished", 0, stage("prepare")));
        assertTrue(store.finishWorkflow(OWNER, "finished", 1));
        long finished = store.workflow(OWNER, "finished").getLong("revision");
        for (int i = 0; i < CAPACITY; i++) {
            assertTrue(store.transitionWorkflow(OWNER, "active_" + i, 0, stage("prepare")));
        }
        long existing = store.workflow(OWNER, "active_0").getLong("revision");
        assertTrue(store.transitionWorkflow(OWNER, "active_0", existing, stage("deliver")));
        assertThrows(IllegalStateException.class, () -> store.transitionWorkflow(OWNER, "extra", 0, stage("prepare")));
        assertThrows(IllegalStateException.class, () ->
                store.transitionWorkflow(OWNER, "finished", finished, stage("prepare")));
        assertEquals(-1, store.workflow(OWNER, "finished").getLong("due"));
        assertTrue(store.transitionWorkflow("other_package", "extra", 0, stage("prepare")));
        assertTrue(store.finishWorkflow(OWNER, "active_0", store.workflow(OWNER, "active_0").getLong("revision")));
        assertTrue(store.transitionWorkflow(OWNER, "finished", finished, stage("reopened")));
        assertFalse(store.finishWorkflow(OWNER, "finished", finished));
    }

    @Test
    void legacyRecordsKeepTheirRevisionsAndOnlyPendingRecordsCount() throws IOException {
        CompoundTag oldEntries = new CompoundTag();
        for (int i = 0; i < CAPACITY - 1; i++) {
            CompoundTag old = stage("done");
            old.putLong("due", -1);
            old.putLong("revision", 9);
            oldEntries.put("finished_" + i, old);
        }
        CompoundTag pending = stage("deliver");
        pending.putLong("revision", 3);
        oldEntries.put("pending", pending);
        CompoundTag oldWorldData = new CompoundTag();
        CompoundTag oldWorkflows = new CompoundTag();
        oldWorkflows.put(OWNER, oldEntries);
        oldWorldData.put("workflows", oldWorkflows);

        ScriptWorldData.Store store = reload(oldWorldData);
        assertTrue(store.isDirty());
        assertEquals(9, store.workflow(OWNER, "finished_0").getLong("revision"));
        assertEquals(-1, store.workflow(OWNER, "finished_0").getLong("due"));
        assertEquals(3, store.workflow(OWNER, "pending").getLong("revision"));
        assertEquals(120, store.workflow(OWNER, "pending").getLong("due"));
        assertTrue(store.transitionWorkflow(OWNER, "new", 0, stage("prepare")));
        assertEquals(10, store.workflow(OWNER, "new").getLong("revision"));
        assertTrue(store.finishWorkflow(OWNER, "pending", 3));
        assertEquals(11, store.workflow(OWNER, "pending").getLong("revision"));
    }

    private ScriptWorldData.Store reload(ScriptWorldData.Store store) throws IOException {
        return reload(store.save(new CompoundTag(), RegistryAccess.EMPTY));
    }

    private ScriptWorldData.Store reload(CompoundTag data) throws IOException {
        Path path = directory.resolve("lattice_script.dat");
        NbtIo.writeCompressed(data, path);
        return ScriptWorldData.Store.load(NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()), RegistryAccess.EMPTY);
    }

    private static CompoundTag stage(String name) {
        CompoundTag stage = new CompoundTag();
        stage.putString("stage", name);
        stage.putString("state", "{}");
        stage.putLong("due", 120);
        return stage;
    }
}
