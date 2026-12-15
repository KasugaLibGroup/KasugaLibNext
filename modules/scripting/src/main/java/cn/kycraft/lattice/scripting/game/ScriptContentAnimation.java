package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.ModelRenderScheduler;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.RenderScheduleMode;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Id;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.StateMachine;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.ParameterSpec;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state.StateVar;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.function.Supplier;

final class ScriptContentAnimation {
    private ScriptContentAnimation() {}

    static FsmAnimatedModel create(Object owner, long discriminator, ResourceLocation instance,
                                  ScriptContentDefinitions.ModelBinding binding, Supplier<Transform> root) {
        return new FsmAnimatedModel(owner, discriminator, instance,
                () -> root.get().scale(binding.scale(), binding.scale(), binding.scale()),
                binding.stateMachine(), binding.id(), binding.member(), null,
                owner instanceof Entity ? model -> ModelRenderScheduler.setMode(model, RenderScheduleMode.VANILLA_RENDERER) : null);
    }

    static @Nullable Map<String, Object> snapshot(@Nullable FsmAnimatedModel model) {
        if (model == null || model.stateMachineId() == null) return null;
        return Map.of("id", model.stateMachineId().toString(), "version", model.machineVersion(),
                "states", model.activeStates());
    }

    static void set(ScriptGame game, Supplier<FsmAnimatedModel> lookup, String id, ScriptValue value, ScriptFunction done)
            throws ScriptException {
        Id key = Id.parse(id);
        JsonElement input = GameData.json(value, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(done, () -> {
            StateMachine<?> machine = requireMachine(game, lookup);
            set(machine, findParameter(machine, key), input);
            return true;
        });
    }

    static void get(ScriptGame game, Supplier<FsmAnimatedModel> lookup, String id, ScriptFunction done) throws ScriptException {
        Id key = Id.parse(id);
        game.call(done, () -> {
            StateMachine<?> machine = requireMachine(game, lookup);
            return get(machine, findParameter(machine, key));
        });
    }

    private static StateMachine<?> requireMachine(ScriptGame game, Supplier<FsmAnimatedModel> lookup) {
        FsmAnimatedModel model = lookup.get();
        if (model == null) throw new IllegalStateException("Target has no content animation");
        StateMachine<?> machine = model.machine(game.runtime.server().overworld());
        if (machine == null) throw new IllegalStateException("State machine definition is unavailable");
        return machine;
    }

    private static StateVar<?> findParameter(StateMachine<?> machine, Id key) {
        for (StateVar<?> variable : machine.declaredVars()) if (variable.id().equals(key)) return variable;
        throw new IllegalArgumentException("Undeclared state machine parameter: " + key);
    }

    private static <T> Object get(StateMachine<?> machine, StateVar<T> variable) {
        JsonElement json = variable.codec().encodeStart(JsonOps.INSTANCE, machine.vars().get(variable)).getOrThrow();
        return GameData.decode(GameData.encodeJson(json, ScriptWorldData.MAX_VALUE_LENGTH));
    }

    private static <T> void set(StateMachine<?> machine, StateVar<T> variable, JsonElement input) {
        ParameterSpec<T> spec = variable instanceof ParameterSpec<T> parameter ? parameter : ParameterSpec.of(variable);
        T value = spec.codec().parse(JsonOps.INSTANCE, input).getOrThrow();
        machine.set(spec, value);
    }
}
