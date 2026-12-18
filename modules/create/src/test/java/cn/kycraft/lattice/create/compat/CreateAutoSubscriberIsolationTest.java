package cn.kycraft.lattice.create.compat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** FML reflects every declared method of automatic subscribers before handler guards can run. */
class CreateAutoSubscriberIsolationTest {
    @Test
    void automaticSubscribersCanResolveTheirMethodTypesWithoutCreate() throws Exception {
        Path output = Path.of(CreateMixinPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Map<String, ClassNode> classes = new HashMap<>();
        try (var files = Files.walk(output.resolve("cn/kycraft/lattice/create"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                var node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                classes.put(node.name, node);
            }
        }
        var unsafe = new ArrayList<String>();
        for (var node : classes.values()) {
            if (node.visibleAnnotations == null || node.visibleAnnotations.stream().noneMatch(
                    annotation -> annotation.desc.equals("Lnet/neoforged/fml/common/EventBusSubscriber;"))) continue;
            boolean needsCreate = requiresCreate(node.name, classes, new HashSet<>());
            for (var method : node.methods) {
                // Class.getDeclaredMethods does not inspect constructors.
                if (method.name.startsWith("<")) continue;
                needsCreate |= requiresCreate(Type.getReturnType(method.desc), classes);
                for (var argument : Type.getArgumentTypes(method.desc)) {
                    needsCreate |= requiresCreate(argument, classes);
                }
                if (method.exceptions != null) {
                    for (String exception : method.exceptions) {
                        needsCreate |= requiresCreate(exception, classes, new HashSet<>());
                    }
                }
            }
            if (needsCreate) unsafe.add(node.name);
        }
        unsafe.sort(String::compareTo);
        assertTrue(unsafe.isEmpty(), "Create-dependent automatic subscribers: " + unsafe);
    }

    private static boolean requiresCreate(Type type, Map<String, ClassNode> classes) {
        if (type.getSort() == Type.ARRAY) return requiresCreate(type.getElementType(), classes);
        return type.getSort() == Type.OBJECT && requiresCreate(type.getInternalName(), classes, new HashSet<>());
    }

    private static boolean requiresCreate(String name, Map<String, ClassNode> classes, Set<String> visited) {
        if (name == null) return false;
        if (name.startsWith("com/simibubi/create/") || name.startsWith("dev/engine_room/flywheel/")
                || name.startsWith("net/createmod/ponder/")) return true;
        ClassNode node = classes.get(name);
        if (node == null || !visited.add(name)) return false;
        if (requiresCreate(node.superName, classes, visited)) return true;
        return node.interfaces.stream().anyMatch(parent -> requiresCreate(parent, classes, visited));
    }
}
