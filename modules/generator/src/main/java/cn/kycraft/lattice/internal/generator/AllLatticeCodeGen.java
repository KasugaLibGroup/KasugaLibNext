package cn.kycraft.lattice.internal.generator;

import cn.kycraft.lattice.internal.generator.generators.reg.RegCodeGen;
import cn.kycraft.lattice.internal.generator.generators.rpc.RpcCodeGen;

import java.util.HashMap;

public class AllLatticeCodeGen {
    public static HashMap<String, CodeGenerator> GENERATORS = new HashMap<>();
    static {
        GENERATORS.put("Reg", new RegCodeGen());
        GENERATORS.put("Rpc", new RpcCodeGen());
    }
}
