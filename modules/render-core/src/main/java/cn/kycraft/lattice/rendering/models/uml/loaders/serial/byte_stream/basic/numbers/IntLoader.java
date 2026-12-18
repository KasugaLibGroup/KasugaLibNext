package cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.basic.numbers;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.basic.DataLoader;

import java.nio.ByteBuffer;

public class IntLoader implements DataLoader<Integer> {
    @Override
    public int length(ByteBuffer buffer) {
        return Integer.BYTES;
    }

    @Override
    public Integer process(ByteBuffer buffer, int length, SerialContext context) {
        return buffer.getInt();
    }
}
