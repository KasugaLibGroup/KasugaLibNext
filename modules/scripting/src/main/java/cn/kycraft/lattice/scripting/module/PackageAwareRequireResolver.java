package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngine;
import cn.kycraft.lattice.scripting.ScriptException;

import java.util.ArrayList;
import java.util.List;

/**
 * Production require branch for package-by-name and in-package relative modules. Plugged into an
 * engine's require resolver after the builtin branches (engine {@link ScriptModule}s and
 * {@link BuiltinModuleRegistry} suppliers), this is what lets a script {@code require("./utils")}
 * or {@code require("@my/pkg")}.
 *
 * <p>Language-neutral: it depends only on {@link ScriptEngine} ({@code loadModule} plus the
 * optional {@link ScriptEngine#getOwningPackage} ownership hook) and on a {@link ModuleResolver},
 * so any engine can reuse it by supplying its own resolver for its own file extension.
 *
 * <p>Relative resolution ({@code ./x}, {@code ../x}) is owner-scoped: the engine tracks which
 * {@link ResolvedPackage} each loaded module/entry belongs to, so {@code ./utils} from
 * {@code scripts/index.js} resolves against <em>that</em> package's resource root. The path is
 * normalized segment-by-segment ({@code .} and empty segments are dropped, {@code ..} pops the
 * previous segment), and a {@code ..} that would climb above the owner package root is rejected
 * (resolve returns {@code null}) — a relative require can never escape its package.
 */
public final class PackageAwareRequireResolver implements RequireResolver {

    private final ScriptEngine engine;
    private final PackageRegistry packageRegistry;
    private final ModuleResolver resolver;

    public PackageAwareRequireResolver(ScriptEngine engine, PackageRegistry packageRegistry, ModuleResolver resolver) {
        this.engine = engine;
        this.packageRegistry = packageRegistry;
        this.resolver = resolver;
    }

    @Override
    public ScriptModuleHandle resolve(String moduleName, String fromSourcePath) throws ScriptException {
        return resolve(moduleName, fromSourcePath, engine.getOwningPackage(fromSourcePath));
    }

    @Override
    public ScriptModuleHandle resolve(String moduleName, String fromSourcePath, ResolvedPackage owner)
            throws ScriptException {
        ResolvedScript script = locate(moduleName, fromSourcePath, owner);
        return script == null ? null : engine.loadModule(script);
    }

    public ResolvedScript locate(String moduleName, String fromSourcePath, ResolvedPackage owner) {
        if (moduleName == null || moduleName.isEmpty()) return null;
        if (!moduleName.startsWith("./") && !moduleName.startsWith("../")) {
            ResolvedPackage dependency = packageRegistry.lookup(moduleName);
            return dependency == null || dependency.engine() != engine.getType()
                    ? null : resolver.locateScript(dependency, List.of());
        }

        List<String> segments = new ArrayList<>();
        if (fromSourcePath != null && fromSourcePath.contains("/")) {
            for (String part : fromSourcePath.substring(0, fromSourcePath.lastIndexOf('/')).split("/")) {
                if (!part.isEmpty() && !part.equals(".")) segments.add(part);
            }
        }
        for (String part : moduleName.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (segments.isEmpty()) return null;
                segments.removeLast();
            } else {
                segments.add(part);
            }
        }
        if (owner != null) return resolver.locateScript(owner, segments);

        // The legacy two-argument entry point has no owner. Accept only an unambiguous match.
        if (segments.isEmpty()) return null;
        ResolvedScript result = null;
        for (ResolvedPackage candidate : packageRegistry.all().values()) {
            if (candidate.engine() != engine.getType()) continue;
            ResolvedScript script = resolver.locateScript(candidate, segments);
            if (script == null) continue;
            if (result != null) return null;
            result = script;
        }
        return result;
    }
}
