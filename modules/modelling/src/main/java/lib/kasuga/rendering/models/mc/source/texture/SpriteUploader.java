package lib.kasuga.rendering.models.mc.source.texture;

import com.mojang.blaze3d.platform.NativeImage;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceMetadata;
import net.neoforged.neoforge.client.textures.SpriteContentsConstructor;
import org.jetbrains.annotations.Nullable;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

@Getter
public class SpriteUploader<T> implements SpriteResourceLoader {

    @NonNull
    private final T resourceIdentifier;

    @NonNull
    private final TextureSource<T> source;

    @NonNull
    private final KasugaTextureManager manager;

    public SpriteUploader(@NonNull KasugaTextureManager manager, @NonNull TextureSource<T> source, @NonNull T resourceIdentifier) {
        this.source = source;
        this.resourceIdentifier = resourceIdentifier;
        this.manager = manager;
    }

    public Optional<InputStream> read() {
        return source.getInput(resourceIdentifier);
    }

    @Override
    public @Nullable SpriteContents loadSprite(ResourceLocation resourceLocation, Resource resource, SpriteContentsConstructor spriteContentsConstructor) {
        if (source instanceof BufferedImageTextureSource && resourceIdentifier instanceof lib.kasuga.structure.Pair<?, ?> pair
                && pair.getSecond() instanceof BufferedImage image) {
            return fromImage(source.toRL(resourceIdentifier), image, spriteContentsConstructor);
        }
        Optional<InputStream> optional = read();
        if (optional.isEmpty()) return null;
        try (InputStream stream = optional.get()) {
            NativeImage image = NativeImage.read(stream);
            return spriteContentsConstructor.create(
                    source.toRL(resourceIdentifier),
                    new FrameSize(image.getWidth(), image.getHeight()),
                    image,
                    ResourceMetadata.EMPTY
            );
        } catch (IOException e) {
            LOGGER.warn("Failed to load sprite from resource: {}", resourceIdentifier, e);
            return null;
        }
    }

    static SpriteContents fromImage(ResourceLocation name, BufferedImage image) {
        return fromImage(name, image, SpriteContents::new);
    }

    /** Copy ARGB rows directly. The original BufferedImage remains owned by its loader. */
    private static SpriteContents fromImage(ResourceLocation name, BufferedImage image, SpriteContentsConstructor factory) {
        int width = image.getWidth();
        int height = image.getHeight();
        NativeImage nativeImage = new NativeImage(width, height, false);
        try {
            int[] row = new int[width];
            boolean packed = image.getType() == BufferedImage.TYPE_INT_ARGB;
            for (int y = 0; y < height; y++) {
                if (packed) image.getRaster().getDataElements(0, y, width, 1, row);
                else image.getRGB(0, y, width, 1, row, 0, width);
                for (int x = 0; x < width; x++) {
                    int argb = row[x];
                    int abgr = (argb & 0xff00ff00) | (argb >>> 16 & 0xff) | (argb & 0xff) << 16;
                    nativeImage.setPixelRGBA(x, y, abgr);
                }
            }
            return factory.create(name, new FrameSize(width, height), nativeImage, ResourceMetadata.EMPTY);
        } catch (RuntimeException | Error failure) {
            nativeImage.close();
            throw failure;
        }
    }
}
