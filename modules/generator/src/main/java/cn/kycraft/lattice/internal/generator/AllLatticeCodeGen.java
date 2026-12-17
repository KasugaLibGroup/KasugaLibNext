package cn.kycraft.lattice.internal.generator;

import cn.kycraft.lattice.internal.generator.generators.reg.RegCodeGen;
import cn.kycraft.lattice.internal.generator.generators.rpc.RpcCodeGen;

import java.util.Map;
import java.util.TreeMap;

public class AllLatticeCodeGen {
    public static Map<String, CodeGenerator> GENERATORS = new TreeMap<>();
    static {
        GENERATORS.put("Reg", new RegCodeGen());
        GENERATORS.put("Rpc", new RpcCodeGen());
    }
}
