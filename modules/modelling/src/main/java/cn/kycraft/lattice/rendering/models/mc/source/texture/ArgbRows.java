package cn.kycraft.lattice.rendering.models.mc.source.texture;

import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBufferByte;
import java.awt.image.Raster;
import java.util.Objects;

/** Read unpremultiplied ARGB rows from the two common PMX source formats. */
public final class ArgbRows {
    private ArgbRows() {}

    public static void read(BufferedImage image, int x, int y, int length, int[] row) {
        Objects.checkFromIndexSize(x, length, image.getWidth());
        Objects.checkIndex(y, image.getHeight());
        Objects.checkFromIndexSize(0, length, row.length);
        Raster raster = image.getRaster();
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) {
            raster.getDataElements(x, y, length, 1, row);
            return;
        }
        if (image.getType() == BufferedImage.TYPE_4BYTE_ABGR
                && raster.getSampleModel() instanceof ComponentSampleModel layout
                && layout.getPixelStride() == 4
                && raster.getDataBuffer() instanceof DataBufferByte buffer && buffer.getNumBanks() == 1) {
            // Band 3 is alpha, the first stored byte. Account for cropped images and row padding.
            int start = buffer.getOffset() + layout.getOffset(x - raster.getSampleModelTranslateX(),
                    y - raster.getSampleModelTranslateY(), 3);
            byte[] bytes = buffer.getData();
            for (int i = 0, p = start; i < length; i++, p += 4) {
                row[i] = bytes[p] << 24 | (bytes[p + 3] & 255) << 16
                        | (bytes[p + 2] & 255) << 8 | (bytes[p + 1] & 255);
            }
            return;
        }
        image.getRGB(x, y, length, 1, row, 0, length);
    }
}
