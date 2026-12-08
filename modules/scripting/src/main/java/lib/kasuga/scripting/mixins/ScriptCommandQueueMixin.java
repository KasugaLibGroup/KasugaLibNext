package lib.kasuga.scripting.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.context.ContextChain;
import lib.kasuga.scripting.game.ScriptCommandResults;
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
    @Unique private List<ScriptCommandResults.Result> kasuga$results;

    @Inject(method = "queueInitialCommandExecution", at = @At("HEAD"))
    private static void kasuga$trackCommand(ExecutionContext<?> context, String command, ContextChain<?> chain,
                                            ExecutionCommandSource<?> source, CommandResultCallback callback, CallbackInfo ci) {
        if (source instanceof CommandSourceStack stack && stack.callback() instanceof ScriptCommandResults.Result result) {
            result.enqueue((ScriptCommandResults.Queue) context);
        }
    }

    @Override
    public void kasuga$trackResult(ScriptCommandResults.Result result) {
        if (kasuga$results == null) kasuga$results = new ArrayList<>();
        kasuga$results.add(result);
    }

    @WrapMethod(method = "close")
    private void kasuga$publishCommandResults(Operation<Void> original) {
        try {
            original.call();
        } finally {
            if (kasuga$results != null) {
                List<ScriptCommandResults.Result> results = kasuga$results;
                kasuga$results = null;
                for (ScriptCommandResults.Result result : results) result.publish();
            }
        }
    }
}
