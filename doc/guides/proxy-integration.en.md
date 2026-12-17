# Integrating Content With the Proxy Kernel

This guide is for mod authors who need block entities, Create devices, or external hosts to drive
model animation. The target is one `ProxyDefinition`, one `ProxySession`, and one
`ManagedAnimationScope` per element instance, with typed ports separating host, logic, and visual
concerns.

Read [Proxy system principles](../explanation/proxy/README.md) first, especially the session
lifecycle, tick/frame boundary, and port definitions.

See the Javadoc for member signatures on [ProxyComposition](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition), [ProxySessionHost](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.proxies.ProxySessionHost), and [ProxyTickers](https://lib.kycraft.cn/docs/reference/README?type=cn.kycraft.lattice.rendering.models.mc.proxies.ProxyTickers). The snippets below keep the integration order and key calls.

## Choose the Host Integration

| Host condition | Recommended integration |
| --- | --- |
| A normal `BlockEntity` or `BlockEntityType` is available | `BlockEntityProxyDefinitions + ProxyTickers` |
| The block already has a ticker that must keep running | `ProxyTickers.forBlockEntity(type, existing)` |
| Client-only visuals with no authoritative machine state | `ProxyTickers.forClientBlockEntity(type)` |
| No Minecraft block-entity lifecycle, such as a Create train visual | Direct `ProxyRuntime.register` / `attach` plus external lifecycle forwarding |

Prefer the type catalog for normal blocks. Do not create a model, scope, or second tick from a
block-entity constructor.

## 1. Define Immutable Input, Output, Command, and Frame Types

These four types are the stable contract between the host adapter and the kernel. Records or
other immutable value objects are good choices.

```java
public record MyInput(float speed, boolean powered) {
}

public record MyOutput(int committedStep) {
}

public enum MyCommand {
    TOGGLE
}

public record MyFrame(float rootAngle) {
}
```

Do not put `StateMachine<?>`, `Level`, `ModelInstance`, or a renderer in these types. They belong
inside a composition or visual, not in a public port value.

## 2. Implement Ports and Assemble a Composition

Create a composition for each element instance. The host supplies the port implementations; pass those ports and target bindings to the composition:

```java
return ProxyComposition.of(
        stepPolicy,
        inputPort,
        controllerPort,
        writeback,
        commandPort,
        visualPort,
        targetBindings
);
```

When a visual needs to replace models, reuse `RigidPartVisualStage` or
`DeferredModelPoseTarget`; do not create another `ManagedAnimationScope`.

When a playback graph is needed, use the extended `ProxyComposition.of(...)` overload and pass
initial `ProxyPlaybackRoot`s, `TargetBinding`s, and a `PlaybackCommandApplierFactory`:

```java
return ProxyComposition.of(
        policy, input, controller, writeback,
        ProxyCommandPort.none(), visual,
        List.of(poseBinding),
        List.of(new ProxyPlaybackRoot("idle", idleBinding)),
        ScopedPlaybackCommandApplier.factory(
                Map.of("idle", idleBinding, "active", activeBinding))
);
```

The controller emits `Play`, `Stop`, `Pause`, `Resume`, `Seek`, `SetSpeed`, `SetBoundaryPolicy`, or
`Replace` via `ControlFrame.commands()`. After the scope is created, the factory binds its
`PlaybackControlPort`; `ScopedPlaybackCommandApplier` stages the playback registry per logical step
and restores it on failure. Definition IDs and clip content belong to the caller's presentation
configuration, while state-to-playback selection rules remain owned by the controller.
`PlaybackCommand.Play.placementStart` may be negative so playback windows such as `PING_PONG` can
continue from a committed intermediate time; it is still advanced by the same `RootTimeline`
without creating a second clock.

Data-driven `proxy_model_be` uses the same Proxy path. A single model can still declare `model`;
when loading multiple sub-parts simultaneously, declare `model_groups`, where each part uses a
stable `id`, model resource, and optional `local` transforms. Registration builds an immutable
`CompiledModelGroup` containing only resolved geometry and part identities; handles,
`ModelInstance`s, and playback state are created in later runtime phases. `model_by_state` selects a
whole group ID, and every group must keep the same ordered list of part IDs so switching groups
preserves `lattice:part_root` target addresses and the visual layer atomically swaps the underlying
model instances. Gameplay interactions and animation policies remain owned by the content mod's
dedicated `Block` and controller.

## 3. Make the Block Entity Implement ProxySessionHost

```java
final class MyBlockEntity extends BlockEntity implements ProxySessionHost {
    private final ProxyAttachToken token = ProxyAttachToken.random();
    @Nullable private ProxySession<?, ?, ?, ?, ?> session;

    // Implement the token/session accessors from ProxySessionHost.
    // Close the session from setRemoved() and onChunkUnloaded().
}
```

The token must remain stable for the life of one element instance. A rebuilt element should get a
new token; never let callbacks from the old visual control the new session. The `ProxySessionHost`
contract owns session installation, access, and closure.

## 4. Declare the Definition During Content Registration

Associate the definition with the `BlockEntityType` in the block/block-entity registration
callback:

```java
BlockEntityProxyDefinitions.register(
        type,
        ResourceLocation.fromNamespaceAndPath("examplemod", "my_proxy"),
        MyProxyComposition::create
);
```

Use `BlockEntityProxyDefinitions.unregister(type)` when that type is removed. Normal content code
should not need to register directly with `ProxyRuntime`; the type catalog handles it.

## 5. Attach Automatically From the Block Ticker

When there is no other ticker:

```java
@Override
public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
        Level level,
        BlockState state,
        BlockEntityType<T> type
) {
    return ProxyTickers.forBlockEntity(type);
}
```

When the block already has a ticker, compose it and let it run first so the proxy observes the
current host state:

```java
return ProxyTickers.forBlockEntity(type, super.getTicker(level, state, type));
```

The first tick attaches the definition, constructs the composition, binds the visual, and enters
ACTIVE. Normal ticks do not call `activate()` manually. A block with authoritative server machine
state must not use `forClientBlockEntity()`.

## 6. Forward Frames, Commands, and Lifecycle Events

Pass render frames without advancing logical time:

```java
session.publishFrame(new MyFrame(frameRoot));
```

Queue host commands so they are applied at the next logical step:

```java
session.submitCommand(MyCommand.TOGGLE);
```

| Situation | Call |
| --- | --- |
| Element is hidden or frozen but may return | `session.suspend()` |
| A suspended element returns | `session.resume()` |
| Model/resource is not ready | `session.waitForResource()` |
| Resource recovered and visual must rebuild | `session.rebind()` |
| Element is destroyed or its chunk unloads | `session.close()` or `host.closeProxySession()` |

`close()` is idempotent and terminal. Do not use `suspend()` as final cleanup or reactivate a
closed session.

## 7. External Host Integration

A Create train has no normal block-entity proxy attachment point. An adapter such as
`CreateBogeyProxyAdapter` can:

1. Register a temporary definition with a stable external `ProxyKey`;
2. Create one attach token;
3. Call `ProxyRuntime.GLOBAL.attach(definition, element, token)`;
4. Forward destroy/hide/show events to `close`, `suspend`, and `resume`;
5. Call `onDetach` and unregister the definition on every failure path.

The external host also owns frame forwarding. Do not send `partialTick` through the logical tick,
and do not create a session per rendered frame.

## 8. What to Test

Use the existing boundary tests as templates:

- [ProxyKernelTest](../../modules/render-core/src/test/java/cn/kycraft/lattice/rendering/models/uml/dynamic/proxy/ProxyKernelTest.java): session ticks,
  frames, commands, revisions, and lifecycle;
- [ProxyKernelBoundaryTest](../../modules/render-core/src/test/java/cn/kycraft/lattice/rendering/models/uml/dynamic/proxy/ProxyKernelBoundaryTest.java): recovery and port
  boundaries;
- [ProxyTickersKernelTest](../../modules/modelling/src/test/java/cn/kycraft/lattice/rendering/models/mc/proxies/ProxyTickersKernelTest.java): automatic first-tick
  attachment;
- [CreateBogeyProxyAdapterTest](../../modules/create/src/test/java/cn/kycraft/lattice/create/client/rendering/CreateBogeyProxyAdapterTest.java): external host
  lifecycle.

At minimum, assert that:

- One tick advances the scope once;
- One render frame does not increase the revision;
- Targets in one batch share a revision;
- The first tick attaches exactly one session;
- Hide/suspend prevents drawing and logical advancement;
- A failed visual replacement preserves the old visual and recovery keeps the original scope;
- Repeated close calls are harmless.

## Troubleshooting

| Symptom | Check first |
| --- | --- |
| Model never appears | Definition registered before the first tick; type/id match; visual bound on the client |
| Animation advances twice per tick | A host, visual, or legacy `ProxyInstance` created another scope |
| Frames duplicate logical events | `publishFrame()` accidentally calls `tick()` or resamples an animation source |
| Model still draws after hide | `suspend()` hides mounted resources instead of only changing session state |
| Host state does not update | `ProxyControllerPort.output()` returns a non-null value; scope/writeback reports no failure |
| Animation restarts after resource reload | `rebind()` reuses the original session instead of rebuilding the scope |
| An old callback controls a new element | Attach tokens are not reused across element rebuilds |

See [Proxy principles](../explanation/proxy/README.md) for the system boundary and lifecycle diagrams.
