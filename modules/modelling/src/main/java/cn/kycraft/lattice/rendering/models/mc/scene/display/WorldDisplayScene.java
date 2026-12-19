package cn.kycraft.lattice.rendering.models.mc.scene.display;

import cn.kycraft.lattice.rendering.models.mc.scene.*;
import java.util.*;

/**
 * Owns a subtree of model, panel, light, weather-filter and scene targets. Each child inherits the
 * scene's transform and visibility. Use the scene on the client render thread and close it to close
 * all its children.
 */
public final class WorldDisplayScene extends WorldDisplayTarget {
    private final List<WorldDisplayTarget> children = new ArrayList<>();

    /**
     * Adds a child target and transfers ownership to this scene.
     *
     * @param target the child model, panel, light or nested scene
     * @param <T> the target type
     * @return the same target for chaining
     * @throws IllegalArgumentException if the addition would form an ownership cycle
     * @throws IllegalStateException if this scene is closed, or the target is closed or already owned
     * @throws NullPointerException if {@code target} is {@code null}
     */
    public <T extends WorldDisplayTarget> T add(T target) {
        requireOpen(); Objects.requireNonNull(target);
        for (Object node=this; node instanceof WorldDisplayTarget parent; node=parent.owner())
            if(node == target) throw new IllegalArgumentException("Display scene cycle");
        target.claim(this);children.add(target);return target;
    }

    /**
     * Lists the targets currently owned directly by this scene.
     *
     * @return an immutable snapshot in insertion order containing the live target references
     */
    public List<WorldDisplayTarget> children() { return List.copyOf(children); }
    /**
     * Detaches and closes a direct child, including any targets it owns. A target outside the
     * direct children is ignored.
     *
     * @param target child to remove
     */
    public void remove(WorldDisplayTarget target) { if(children.remove(target)) target.close(); }
    @Override protected void tickChildren(long tick,double dt) { for(var child:List.copyOf(children)) child.tick(tick,dt); }
    @Override protected Snapshot contentSnapshot(LayerLayout layout,float partial) {
        var parts=new ArrayList<Part>();ModelBounds bounds=null;
        for(int i=0;i<children.size();i++) {
            var frame=children.get(i).snapshot(layout,partial); if(frame==null)continue;
            bounds=bounds==null?frame.bounds():bounds.union(frame.bounds());
            String prefix=i+"/";
            for(var p:frame.parts())parts.add(new Part(prefix+p.id(),p.layer(),p.bounds(),p.renderer(),p.picker()));
        }
        return bounds==null?null:new Snapshot(bounds,parts);
    }
    @Override protected List<Panel> contentPanels() { return children.stream().flatMap(c -> c.panels().stream()).toList(); }
    @Override protected List<Light> contentLights() {
        List<Light> result = new ArrayList<>();
        for (WorldDisplayTarget child : children) result.addAll(child.lights());
        return result;
    }
    @Override protected List<WeatherFilter> contentWeatherFilters() {
        List<WeatherFilter> result = new ArrayList<>();
        for (WorldDisplayTarget child : children) result.addAll(child.weatherFilters());
        return result;
    }
    @Override protected void closeContent() {
        RuntimeException failure=null;
        for(var c:children)try { c.close(); }catch(RuntimeException e){if(failure==null)failure=e;else failure.addSuppressed(e);}
        children.clear();if(failure!=null)throw failure;
    }
}
