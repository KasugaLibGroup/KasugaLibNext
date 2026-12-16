package cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;

import java.nio.ByteBuffer;

public interface StreamLoader {

    Object load(ByteBuffer buffer, SerialContext context);
}
