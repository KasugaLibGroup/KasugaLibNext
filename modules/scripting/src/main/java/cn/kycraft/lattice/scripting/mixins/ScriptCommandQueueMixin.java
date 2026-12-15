package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.context.ContextChain;
import cn.kycraft.lattice.scripting.game.ScriptCommandResults;
import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ExecutionCommandSource;
import net.minecraft.commands.execution.ExecutionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(ExecutionContext.class)
abstract class ScriptCommandQueueMixin implements ScriptCommandResults.Queue {
    @Unique private List<ScriptCommandResults.Result> lattice$results;

    @Inject(method = "queueInitialCommandExecution", at = @At("HEAD"))
    private static void lattice$trackCommand(ExecutionContext<?> context, String command, ContextChain<?> chain,
                                            ExecutionCommandSource<?> source, CommandResultCallback callback, CallbackInfo ci) {
        if (source instanceof CommandSourceStack stack && stack.callback() instanceof ScriptCommandResults.Result result) {
            result.enqueue((ScriptCommandResults.Queue) context);
        }
    }

    @Override
    public void lattice$trackResult(ScriptCommandResults.Result result) {
        if (lattice$results == null) lattice$results = new ArrayList<>();
        lattice$results.add(result);
    }

    @WrapMethod(method = "close")
    private void lattice$publishCommandResults(Operation<Void> original) {
        try {
            original.call();
        } finally {
            if (lattice$results != null) {
                List<ScriptCommandResults.Result> results = lattice$results;
                lattice$results = null;
                for (ScriptCommandResults.Result result : results) result.publish();
            }
        }
    }
}
