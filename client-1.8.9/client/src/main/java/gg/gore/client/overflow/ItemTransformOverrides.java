/**
 * OverflowAnimations
 * The all-you-could-want legacy animations mod for modern minecraft versions.
 * Brings back animations from the 1.7/1.8 era and more.
 * <p>
 * Copyright (C) 2024-2027 lowercasebtw
 * Copyright (C) 2024-2027 mixces
 * Copyright (C) 2024-2027 Contributors to the project retain their copyright
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 * <p>
 * "MINECRAFT" LINKING EXCEPTION TO THE GPL
 */
// Modified for Gore Client, 2026-12-23: uses Gore's settings and reads each vanilla model only when its item is first drawn.
// 2026-12-24: drawnModel, so a pack that moves only some of the bow models no longer bends the drawn bow.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.overflow;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.model.block.BlockModel;
import net.minecraft.client.render.model.block.ModelTransformations;
import net.minecraft.client.resource.ModelIdentifier;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.client.render.item.ItemModelShaper;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.resource.Identifier;
import net.minecraft.util.registry.MappedRegistry;

/** Leaves items alone when a resource pack gives them its own position. */
public final class ItemTransformOverrides {
    private static MappedRegistry<ModelIdentifier, BakedModel> models;
    private static Map<BakedModel, ModelIdentifier> names;
    private static final Map<BakedModel, ModelTransformations> VANILLA = new IdentityHashMap<>();

    private ItemTransformOverrides() {
    }

    public static boolean usesLegacyFirstPerson(final ItemStack stack, final BakedModel model) {
        return OverflowSettings.on(OverflowSettings.positionField(stack)) && !isOverridden(model, ModelTransformations.Type.FIRST_PERSON);
    }

    public static boolean usesLegacyThirdPerson(final BakedModel model) {
        return OverflowSettings.on(OverflowSettings.THIRD_PERSON) && !isOverridden(model, ModelTransformations.Type.THIRD_PERSON);
    }

    private static final ModelIdentifier[] PULLING = {new ModelIdentifier("bow_pulling_0", "inventory"),
            new ModelIdentifier("bow_pulling_1", "inventory"), new ModelIdentifier("bow_pulling_2", "inventory")};
    private static final ModelIdentifier CAST = new ModelIdentifier("fishing_rod_cast", "inventory");

    /**
     * The model the game really draws. A drawn bow and a cast rod have their own, and a resource pack may move only some
     * of them, so the pose has to be judged and undone with the same one.
     */
    public static BakedModel drawnModel(final LivingEntity holder, final ItemStack stack) {
        final ItemModelShaper shaper = Minecraft.getInstance().getItemRenderer().getModelShaper();
        if (holder instanceof PlayerEntity) {
            final PlayerEntity player = (PlayerEntity) holder;
            if (stack.getItem() == Items.BOW && player.getItemInUse() != null) {
                final int drawn = stack.getUseDuration() - player.getItemUseTimer();
                if (drawn > 0) {
                    return shaper.getManager().getModel(PULLING[drawn >= 18 ? 2 : drawn > 13 ? 1 : 0]);
                }
            } else if (stack.getItem() == Items.FISHING_ROD && player.fishingBobber != null) {
                return shaper.getManager().getModel(CAST);
            }
        }
        return shaper.getModel(stack);
    }

    private static boolean isOverridden(final BakedModel model, final ModelTransformations.Type type) {
        final ModelTransformations vanilla = vanilla(model);
        return vanilla != null && !vanilla.get(type).equals(model.getTransformations().get(type));
    }

    private static ModelTransformations vanilla(final BakedModel model) {
        if (VANILLA.containsKey(model)) {
            return VANILLA.get(model);
        }
        if (names == null) {
            if (models == null) {
                return null;
            }
            names = new IdentityHashMap<>();
            for (final ModelIdentifier id : models.keySet()) {
                if ("inventory".equals(id.getVariant())) {
                    names.put(models.get(id), id);
                }
            }
        }
        ModelTransformations loaded = null;
        final ModelIdentifier id = names.get(model);
        if (id != null) {
            final Identifier location = new Identifier(id.getNamespace(), "models/item/" + id.getPath() + ".json");
            try (Reader reader = new InputStreamReader(Minecraft.getInstance().getResourcePacks().defaultPack.getResource(location), StandardCharsets.UTF_8)) {
                loaded = BlockModel.fromJson(reader).getTransformations();
            } catch (final IOException ignored) {
            }
        }
        VANILLA.put(model, loaded);
        return loaded;
    }

    public static void reload(final MappedRegistry<ModelIdentifier, BakedModel> registry) {
        models = registry;
        names = null;
        VANILLA.clear();
    }
}
