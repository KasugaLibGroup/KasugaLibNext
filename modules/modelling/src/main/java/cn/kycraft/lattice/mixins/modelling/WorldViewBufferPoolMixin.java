package cn.kycraft.lattice.mixins.modelling;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import cn.kycraft.lattice.rendering.output.mc.CameraBufferPool;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.SectionBufferBuilderPool;
import org.spongepowered.asm.mixin.*;
import java.util.Queue;
@Mixin(SectionBufferBuilderPool.class) abstract class WorldViewBufferPoolMixin implements CameraBufferPool {
    @Shadow @Final private Queue<SectionBufferBuilderPack> freeBuffers;
    @Unique private boolean lattice$owned, lattice$closed;
    public synchronized void lattice$own() { lattice$owned = true; }
    public synchronized void lattice$close() {
        lattice$closed = true;
        SectionBufferBuilderPack pack;
        while ((pack = freeBuffers.poll()) != null) pack.close();
    }
    @WrapMethod(method = "acquire")
    private SectionBufferBuilderPack lattice$acquire(Operation<SectionBufferBuilderPack> original) {
        if (!lattice$owned) return original.call();
        synchronized (this) { return lattice$closed ? null : original.call(); }
    }
    @WrapMethod(method = "release")
    private void lattice$release(SectionBufferBuilderPack pack, Operation<Void> original) {
        if (!lattice$owned) { original.call(pack); return; }
        synchronized (this) { if (lattice$closed) pack.close(); else original.call(pack); }
    }
}
