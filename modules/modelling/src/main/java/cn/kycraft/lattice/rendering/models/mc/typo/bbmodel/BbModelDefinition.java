package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.mc.util.Direction;
import cn.kycraft.lattice.rendering.models.mc.util.ModelJson;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Decoded subset of native Blockbench data used by the UML model loader. Parsing freezes the outer
 * collections, but vectors, UV arrays and component JSON remain mutable. Treat the returned values
 * as read-only while building a model.
 *
 * @param textureWidth default texture width in pixels
 * @param textureHeight default texture height in pixels
 * @param textures texture definitions, in source order
 * @param elements geometry definitions keyed by exported element ID
 * @param outliner authored grouping and element references
 * @param animations decoded animation clips
 * @param components optional Lattice model-component JSON
 */
public record BbModelDefinition(
        int textureWidth,
        int textureHeight,
        List<Texture> textures,
        Map<String, Element> elements,
        List<OutlineNode> outliner,
        List<BbModelAnimation> animations,
        JsonObject components
) {
    /**
     * Creates a definition without Lattice model components.
     *
     * <p>This constructor retains the supplied collections. Unlike {@link #parse}, it does not
     * copy containers or normalize the source data.
     *
     * @param textureWidth project texture width in pixels
     * @param textureHeight project texture height in pixels
     * @param textures texture entries in array-index order
     * @param elements geometry definitions indexed by element ID
     * @param outliner authored group tree and element references
     * @param animations decoded animation definitions
     */
    public BbModelDefinition(int textureWidth, int textureHeight, List<Texture> textures,
                             Map<String, Element> elements, List<OutlineNode> outliner,
                             List<BbModelAnimation> animations) {
        this(textureWidth, textureHeight, textures, elements, outliner, animations, null);
    }
    /**
     * Decodes Blockbench JSON without loading texture images.
     *
     * <p>A missing project resolution defaults to 16 by 16 pixels. Element keys prefer UUID,
     * then ID; a duplicate key retains the last decoded element. Cube-face entries with an
     * unrecognized direction or a missing or non-four-component UV rectangle are skipped.
     * Outliner objects use matching group UUID metadata where present, but take children
     * from the outliner itself.
     *
     * @param input complete native Blockbench model JSON object
     * @return the file's geometry, outliner, animation and component definitions
     * @throws com.google.gson.JsonParseException if Gson rejects the model JSON
     */
    public static BbModelDefinition parse(String input) {
        Input root = ModelJson.GSON.fromJson(input, Input.class);
        int width = root.resolution.width, height = root.resolution.height;
        List<Texture> textures = new ArrayList<>();
        for (int index = 0; index < root.textures.size(); index++) {
            TextureInput texture = root.textures.get(index);
            textures.add(new Texture(index, texture.id == null ? Integer.toString(index) : texture.id,
                    texture.name == null ? "texture_" + index : texture.name, texture.source,
                    texture.width == null ? width : texture.width, texture.height == null ? height : texture.height,
                    texture.uvWidth == null ? width : texture.uvWidth, texture.uvHeight == null ? height : texture.uvHeight,
                    "emissive".equals(texture.renderMode)));
        }
        Map<String, Element> elements = new HashMap<>();
        for (JsonObject value : root.elements) {
            ElementInput element = ModelJson.GSON.fromJson(value, ElementInput.class);
            String id = element.uuid != null ? element.uuid : element.id != null ? element.id : "element_" + value.hashCode();
            Map<Direction, Face> cubeFaces = new HashMap<>();
            List<MeshFace> meshFaces = new ArrayList<>();
            if ("mesh".equals(element.type)) {
                for (JsonObject faceJson : element.faces.values()) {
                    MeshFaceInput face = ModelJson.GSON.fromJson(faceJson, MeshFaceInput.class);
                    meshFaces.add(new MeshFace(face.vertices, face.uv, face.texture == null ? -1 : face.texture));
                }
            } else {
                element.faces.forEach((name, faceJson) -> {
                    try {
                        Direction direction = Direction.fromString(name);
                        CubeFaceInput face = ModelJson.GSON.fromJson(faceJson, CubeFaceInput.class);
                        if (face.uv == null || face.uv.length != 4) throw new IllegalArgumentException("Expected four UV components");
                        cubeFaces.put(direction, new Face(face.uv, face.texture == null ? -1 : face.texture, face.rotation));
                    } catch (IllegalArgumentException ignored) {
                        // Blockbench includes editor-only face keys with no Minecraft direction.
                    }
                });
            }
            elements.put(id, new Element(id, element.type, element.visibility && element.export,
                    element.from, element.to, element.origin, element.rotation, Map.copyOf(cubeFaces),
                    "mesh".equals(element.type) ? Map.copyOf(element.vertices) : Map.of(), List.copyOf(meshFaces)));
        }
        Map<String, GroupInput> groups = new HashMap<>();
        for (GroupInput group : root.groups) if (!group.uuid.isEmpty()) groups.put(group.uuid, group);
        List<OutlineNode> outliner = root.outliner.stream().map(value -> outline(value, groups)).toList();
        List<BbModelAnimation> animations = root.animations.stream().map(BbModelAnimation::parse).toList();
        return new BbModelDefinition(width, height, List.copyOf(textures), Map.copyOf(elements), outliner, animations, root.components);
    }

    private static OutlineNode outline(JsonElement value, Map<String, GroupInput> groups) {
        if (value.isJsonPrimitive()) return new ElementNode(ModelJson.GSON.fromJson(value, String.class));
        GroupInput group = ModelJson.GSON.fromJson(value, GroupInput.class);
        GroupInput meta = groups.getOrDefault(group.uuid, group);
        Boolean boneVisible = meta.visible == null ? group.visible : meta.visible;
        return new GroupNode(meta.name, meta.visibility && meta.export, !Boolean.FALSE.equals(boneVisible),
                meta.origin, meta.rotation,
                group.children.stream().map(child -> outline(child, groups)).toList());
    }

    private static final class Input {
        @SerializedName(ModelComponents.KEY) JsonObject components;
        Resolution resolution = new Resolution();
        List<TextureInput> textures = List.of();
        List<JsonObject> elements = List.of(), animations = List.of();
        List<GroupInput> groups = List.of();
        List<JsonElement> outliner = List.of();
    }
    private static final class Resolution { Integer width = 16, height = 16; }
    private static final class TextureInput {
        String id, name, source = "";
        @SerializedName("render_mode") String renderMode;
        Integer width, height, uvWidth, uvHeight;
    }
    private static final class ElementInput {
        String type = "cube", uuid, id;
        Boolean visibility = true, export = true;
        Vector3f from = new Vector3f(), to = new Vector3f(), origin = new Vector3f(), rotation = new Vector3f();
        Map<String, Vector3f> vertices = Map.of();
        Map<String, JsonObject> faces = Map.of();
    }
    private static class FaceInput {
        @JsonAdapter(TextureIndexAdapter.class) Integer texture = -1;
    }
    private static final class CubeFaceInput extends FaceInput {
        float[] uv;
        Integer rotation = 0;
    }
    private static final class MeshFaceInput extends FaceInput {
        List<String> vertices;
        Map<String, Vector2f> uv = Map.of();
    }
    private static final class GroupInput {
        String uuid = "", name = "";
        Vector3f origin, rotation = new Vector3f();
        Boolean visibility = true, export = true;
        Boolean visible;
        List<JsonElement> children = List.of();
    }
    private static final class TextureIndexAdapter implements JsonDeserializer<Integer> {
        @Override public Integer deserialize(JsonElement value, java.lang.reflect.Type type,
                                             com.google.gson.JsonDeserializationContext context) {
            if (value.isJsonNull() || value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) return -1;
            return context.deserialize(value, Integer.class);
        }
    }

    /**
     * One texture entry, preserving separate image dimensions and UV-canvas dimensions.
     *
     * @param index zero-based position in the source textures array, used by face references
     * @param id exported identifier, or the index as text when omitted; not the face index
     * @param name exported name, defaulting to {@code texture_} plus the index
     * @param source exported locator or embedded image data, not decoded by {@link #parse}
     * @param width declared image width in pixels, defaulting to the project width
     * @param height declared image height in pixels, defaulting to the project height
     * @param uvWidth horizontal UV-canvas span in pixels, defaulting to the project width
     * @param uvHeight vertical UV-canvas span in pixels, defaulting to the project height
     * @param emissive whether nonzero alpha stores inverse emission in the Blockbench texture
     */
    public record Texture(int index, String id, String name, String source, int width, int height,
                          int uvWidth, int uvHeight, boolean emissive) {
        /**
         * Creates a texture with ordinary alpha coverage. All arguments follow the canonical
         * texture constructor, with {@code emissive} defaulting to {@code false}.
         */
        public Texture(int index, String id, String name, String source, int width, int height,
                       int uvWidth, int uvHeight) {
            this(index, id, name, source, width, height, uvWidth, uvHeight, false);
        }
    }

    /**
     * A cube-style or mesh element in the model's authored coordinate system.
     *
     * <p>During parsing cube and mesh fields are separated; the other geometry collection is empty.
     * Vectors are not copied by their accessors.
     *
     * @param id element key referenced by the outliner
     * @param type exported element type; only {@code mesh} selects mesh parsing
     * @param visible whether both the element visibility and export flags were set
     * @param from start corner of a cube, in Blockbench pixels
     * @param to opposite corner of a cube, in Blockbench pixels
     * @param origin pivot in Blockbench pixels
     * @param rotation Euler angles in degrees; the loader uses XYZ for meshes and ZYX for cubes
     * @param cubeFaces cube UV rectangles keyed by direction
     * @param vertices named mesh vertices in Blockbench pixels
     * @param meshFaces mesh polygons that refer to names in {@code vertices}
     */
    public record Element(String id, String type, boolean visible, Vector3f from, Vector3f to, Vector3f origin,
                          Vector3f rotation, Map<Direction, Face> cubeFaces, Map<String, Vector3f> vertices,
                          List<MeshFace> meshFaces) {}

    /**
     * One decoded cube face with pixel UV coordinates.
     *
     * @param uv mutable four-element rectangle {@code [u0, v0, u1, v1]}
     * @param texture zero-based texture-array reference, or {@code -1} for no reference
     * @param rotation authored face UV rotation in degrees
     */
    public record Face(float[] uv, int texture, int rotation) {}

    /**
     * One mesh polygon, before the loader's rendering geometry conversion.
     *
     * @param vertices authored vertex-name sequence for this face
     * @param uvs pixel UV coordinates keyed by vertex name
     * @param texture zero-based texture-array reference, or {@code -1} for no reference
     */
    public record MeshFace(List<String> vertices, Map<String, Vector2f> uvs, int texture) {}

    /**
     * Node in the authored outliner: either a nested group or a reference to an element.
     */
    public sealed interface OutlineNode permits ElementNode, GroupNode {}

    /**
     * An outliner leaf that refers to an entry in {@link BbModelDefinition#elements()}.
     *
     * @param elementId exported element ID; the loader skips unknown references
     */
    public record ElementNode(String elementId) implements OutlineNode {}

    /**
     * An authored outliner group. Named groups become bones; unnamed groups still apply
     * their transforms, but descendants use the nearest named bone or the root.
     *
     * @param name exported group name, or empty for a group that does not create a bone
     * @param visible whether this group's geometry participates in the bake; ancestor flags also apply
     * @param boneVisible initial visibility of the bone the group creates, separate from bake visibility
     * @param origin group pivot in Blockbench pixels, or null; absent means zero for baked geometry
     *        and a fallback derived from the resolved child origins for the bone pivot
     * @param rotation authored Euler angles in degrees, composed ZYX by the loader
     * @param children authored child nodes, in outliner order
     */
    public record GroupNode(String name, boolean visible, boolean boneVisible, @Nullable Vector3f origin,
                            Vector3f rotation, List<OutlineNode> children) implements OutlineNode {
        /**
         * Creates a group with its initial bone visibility enabled independently of bake visibility.
         *
         * @param name group name, or empty for a group without its own bone
         * @param visible whether this group's geometry participates in the bake
         * @param origin pivot in Blockbench pixels, or null for no explicitly authored pivot
         * @param rotation Euler angles in degrees
         * @param children authored child nodes
         */
        public GroupNode(String name, boolean visible, @Nullable Vector3f origin, Vector3f rotation,
                         List<OutlineNode> children) {
            this(name, visible, true, origin, rotation, children);
        }
    }
}
