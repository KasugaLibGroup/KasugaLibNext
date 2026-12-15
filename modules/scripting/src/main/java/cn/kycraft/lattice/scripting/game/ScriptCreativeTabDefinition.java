package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.core.resource.routing.StrictResourceJson;
import cn.kycraft.lattice.registration.minecraft.creative_tab.CreativeTabReg;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

record ScriptCreativeTabDefinition(String title, String titleKey, ResourceLocation icon, List<ResourceLocation> items, boolean search) {
    static ScriptCreativeTabDefinition parse(JsonObject options) {
        ScriptContentDefinitions.Options fields = new ScriptContentDefinitions.Options(options);
        Set<ResourceLocation> items = new LinkedHashSet<>();
        for (JsonElement item : StrictResourceJson.array(options, "items")) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("Expected a creative tab item ID");
            }
            items.add(GameData.id(item.getAsString()));
        }
        options.remove("items");
        if (items.size() > 256) throw new IllegalArgumentException("Too many creative tab items");
        String title = fields.string("title", "");
        String titleKey = fields.string("titleKey", "");
        if (!title.isEmpty() && !titleKey.isEmpty() || title.length() > 128 || titleKey.length() > 128) {
            throw new IllegalArgumentException("Specify one creative tab title or translation key up to 128 characters");
        }
        ScriptCreativeTabDefinition result = new ScriptCreativeTabDefinition(title, titleKey,
                GameData.id(fields.string("icon", "minecraft:chest")), List.copyOf(items), fields.flag("search", false));
        fields.finish();
        return result;
    }

    void register(ResourceLocation id) {
        Component name = titleKey.isEmpty() ? Component.literal(title.isEmpty() ? id.getPath() : title) : Component.translatable(titleKey);
        CreativeTabReg tab = new CreativeTabReg(id.getPath()).title(name)
                .icon(() -> new ItemStack(ScriptItem.resolve(icon)))
                .displayItems((context, output) -> {
                    for (ResourceLocation key : items) output.accept(ScriptItem.resolve(key));
                });
        if (search) tab.withSearchBar();
        tab.withProperty(ResourceLocation.class, key -> id).setParent(LatticeApplication.REGISTRY);
    }

    void validateItems() {
        ScriptItem.resolve(icon);
        for (ResourceLocation id : items) ScriptItem.resolve(id);
    }
}
