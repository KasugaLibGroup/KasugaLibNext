package cn.kycraft.lattice.core.resource;

import cn.kycraft.lattice.core.holder.Holder;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.resource.pack.ScopedVanillaFileResourcePack;
import cn.kycraft.lattice.core.resource.pack.ScopedVanillaPathResourcePack;
import cn.kycraft.lattice.core.resource.pack.VfsBackedPackResources;
import cn.kycraft.lattice.mixins.*;
import net.minecraft.server.packs.CompositePackResources;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public class ScopedResourceManager implements ResourceManagerReloadListener {
    private volatile ResourceManager resourceManager;
    private List<ScopedPackResources> packResources = new ArrayList<>();
    private final Set<ScopedPackResources> serverPacks = Collections.newSetFromMap(new IdentityHashMap<>());
    private List<ScopedResourcePackListener> listeners = new ArrayList<>();

    public ScopedResourceManager(ResourceManager resourceManager) {
        reload(resourceManager);
    }

    public void reload(ResourceManager rm) {
        this.resourceManager = rm;
        packResources.clear();
        serverPacks.clear();
        Iterator<PackResources> vanillaPacks  = rm.listPacks().iterator();
        while(vanillaPacks.hasNext()) {
            adapt(vanillaPacks.next(), false);
        }
        for (ScopedResourcePackListener listener : listeners) {
            listener.onReloaded(this);
        }
    }

    /** The vanilla resource manager this scoped manager wraps. */
    public ResourceManager getResourceManager() {
        return resourceManager;
    }

    public cn.kycraft.lattice.core.resource.pack.McManagedResourceView managedView(net.minecraft.server.packs.PackType type) {
        return new cn.kycraft.lattice.core.resource.pack.McManagedResourceView(() -> resourceManager, type);
    }

    @Override
    public void onResourceManagerReload(@NotNull ResourceManager rm) {
        this.reload(rm);
    }

    private void adapt(PackResources next, boolean inheritedServerSource) {
        boolean serverSource = inheritedServerSource || next.location().source() == PackSource.SERVER;
        if(next instanceof CompositePackResources composite) {
            adapt(((CompositePackResourcesAccess) composite).getPrimaryPackResources(), serverSource);
            for (PackResources resources : ((CompositePackResourcesAccess) composite).getPackResourcesStack()) {
                adapt(resources, serverSource);
            }
        } else if(next instanceof VfsBackedPackResources vfsBacked) {
            add(vfsBacked.asScopedPackResources(), serverSource);
        } else if(next instanceof PathPackResources path) {
            add(new ScopedVanillaPathResourcePack(((PathPackResourcesMixin) path).getRoot(), path), serverSource);
        } else if(next instanceof FilePackResources file) {
            add(new ScopedVanillaFileResourcePack(((SharedZipFileAccessAccess)((FilePackResourcesMixin)file).getZipFileAccess()).invokeGetOrCreateZipFile()), serverSource);
        }
    }

    private void add(ScopedPackResources resources, boolean serverSource) {
        packResources.add(resources);
        if (serverSource) serverPacks.add(resources);
    }

    /** Packs supplied by the connected multiplayer server for this reload. */
    public Set<ScopedPackResources> getServerSuppliedPacks() {
        return Set.copyOf(serverPacks);
    }

    public List<ScopedPackResources> getPackResources() {
        return packResources;
    }

    public void addListener(ScopedResourcePackListener listener) {
        listeners.add(listener);
        listener.onReloaded(this);
    }
}
