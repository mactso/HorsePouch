package com.mactso.horsepouch.common.items;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.client.multiplayer.ClientLevel;

import net.minecraft.client.renderer.item.properties.conditional.ConditionalItemModelProperty;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Returns true if the Horse Pouch ItemStack contains a stored steed.
 * Used as a ConditionalItemModelProperty for JSON item model overrides.
 */
public record Full() implements ConditionalItemModelProperty {
    public static final MapCodec<Full> MAP_CODEC = MapCodec.unit(new Full());

    @Override
    public boolean get(ItemStack itemStackIn, @Nullable ClientLevel level, @Nullable LivingEntity entity, int i, ItemDisplayContext ctx) {
        // Step 1: Get the CustomData from the ItemStack
        CustomData cData = itemStackIn.get(DataComponents.CUSTOM_DATA);

        // Step 2: Check if the CustomData exists and contains the stored entity key
        if (cData != null) {
            CompoundTag tag = cData.copyTag();
            if (tag.contains(HorsePouchItem.STORED_ENTITY_DATA_TAG)) {
                return true; // bag is full of a steed
            }
        }

        // Step 3: No stored steed found
        return false;
    }

    @Override
    public MapCodec<Full> type() {
        return MAP_CODEC;
    }
}
