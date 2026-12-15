package cn.kycraft.lattice.registration.data_driven.handler;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.NonNullFields;

@NonNullFields
public record RegistryGroupDef(String id, String parent, JsonObject properties, JsonObject itemProperties) {}
