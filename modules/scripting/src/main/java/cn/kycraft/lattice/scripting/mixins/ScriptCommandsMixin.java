package cn.kycraft.lattice.scripting.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.brigadier.ParseResults;
import cn.kycraft.lattice.scripting.game.ScriptCommandResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
abstract class ScriptCommandsMixin {
    @Inject(method = "performCommand", at = @At(value = "NEW", target = "net/neoforged/neoforge/event/CommandEvent"))
    private void lattice$observeCommand(ParseResults<CommandSourceStack> parse, String command, CallbackInfo callback,
                                       @Local LocalRef<CommandSourceStack> executionSource,
                                       @Share("commandResult") LocalRef<ScriptCommandResults.Result> resultRef) {
        CommandSourceStack source = executionSource.get();
        ScriptCommandResults.Result result = ScriptCommandResults.observe(source, command, parse.getContext().getNodes(), false);
        if (result == null) return;

        // Commands uses this local as the execution source after posting CommandEvent.
        executionSource.set(source.withCallback(result));
        resultRef.set(result);
    }

    @Inject(method = "performCommand", at = @At("RETURN"))
    private void lattice$finishCommand(ParseResults<CommandSourceStack> parse, String command, CallbackInfo callback,
                                      @Share("commandResult") LocalRef<ScriptCommandResults.Result> resultRef) {
        ScriptCommandResults.Result result = resultRef.get();
        if (result != null) result.afterDispatch();
    }
}
