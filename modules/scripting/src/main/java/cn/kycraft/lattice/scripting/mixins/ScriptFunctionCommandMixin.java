package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.context.ContextChain;
import cn.kycraft.lattice.scripting.game.ScriptCommandResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ExecutionCommandSource;
import net.minecraft.commands.execution.ChainModifiers;
import net.minecraft.commands.execution.ExecutionContext;
import net.minecraft.commands.execution.Frame;
import net.minecraft.commands.execution.tasks.BuildContexts;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(BuildContexts.class)
abstract class ScriptFunctionCommandMixin<T extends ExecutionCommandSource<T>> {
    @Shadow @Final private String commandInput;
    @Shadow @Final private ContextChain<T> command;

    @WrapMethod(method = "execute")
    private void lattice$observeFunctionLine(T originalSource, List<T> sources, ExecutionContext<T> context,
                                            Frame frame, ChainModifiers modifiers, Operation<Void> original) {
        if (!((Object) this instanceof BuildContexts.Unbound<?>) || !(originalSource instanceof CommandSourceStack source)) {
            original.call(originalSource, sources, context, frame, modifiers);
            return;
        }
        ScriptCommandResults.Result result = ScriptCommandResults.observe(source, commandInput, command.getTopContext().getNodes(), true);
        if (result == null) {
            original.call(originalSource, sources, context, frame, modifiers);
            return;
        }
        result.enqueue((ScriptCommandResults.Queue) context);
        // The unbound function line starts with one source, before redirects and forks.
        @SuppressWarnings("unchecked")
        T observed = (T) source.withCallback(result);
        original.call(observed, List.of(observed), context, frame, modifiers);
    }
}
