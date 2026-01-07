package com.mactso.horsepouch.common.items;

import java.util.Optional;
import java.util.function.Consumer;

import com.mactso.horsepouch.common.util.MyUtility;
import com.mactso.horsepouch.modloader.config.MyConfig;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Item that stores and restores a tamed steed using serialized entity data.
 * <p>
 * Empty pouches stack normally while filled pouches are isolated via CustomData.
 * Handles tooltip rendering, entity serialization, inventory merging, and
 * overflow-safe dropping. All entity operations are server-side only.
 * 
 */
public class HorsePouchItem extends Item {

	public static final String STORED_ENTITY_DATA_TAG = "StoredEntityData";

	public HorsePouchItem(Properties properties) {
		super(properties);
	}

	/** Adds contextual tooltip text describing the pouch contents. */
	@Override
	public void appendHoverText(ItemStack itemStackIn, TooltipContext context,
			TooltipDisplay tooltipDisplay, Consumer<Component> tooltipOutput,
			TooltipFlag tooltipFlag) {

		CustomData data = itemStackIn.get(DataComponents.CUSTOM_DATA);

		if (!holdsSteed(data)) {
			tooltipOutput.accept(Component.translatable("item.horsepouch.horse_pouch.empty"));
			return;
		}

		CompoundTag rootTag = data.copyTag();
		Optional<CompoundTag> optEntityData = rootTag.getCompound(STORED_ENTITY_DATA_TAG);
		CompoundTag entityData = optEntityData.orElse(new CompoundTag());

		Optional<String> idStringOpt = entityData.getString("id");
		EntityType<?> entityType = idStringOpt.flatMap(EntityType::byString).orElse(null);

		String description = entityType != null
				? EntityType.getKey(entityType).getPath()
				: "Unknown steed";

		MutableComponent bagTip =
				Component.translatable("item.horsepouch.horse_pouch.holding", description);

		if (entityData.contains("CustomName")) {
			Component name = entityData.read("CustomName",
					ComponentSerialization.CODEC)
					.orElse(Component.literal(" ?Name? "));
			bagTip = Component.translatable(
					"item.horsepouch.horse_pouch.holding_named", description, name);
		}

		tooltipOutput.accept(bagTip);
	}

	/** Removes stored entity data, returning the pouch to an empty state. */
	private void emptyTheHorsePouch(ItemStack itemStack) {
		CustomData.update(DataComponents.CUSTOM_DATA, itemStack,
				t -> t.remove(STORED_ENTITY_DATA_TAG));
	}

	/** Computes a valid spawn position adjacent to the targeted block if needed. */
	private BlockPos getRestorePos(Level level, BlockPos blockpos,
			Direction direction, BlockState blockstate) {

		return blockstate.getCollisionShape(level, blockpos).isEmpty()
				? blockpos
				: blockpos.relative(direction);
	}

	/** Returns true if the pouch contains serialized steed data. */
	private boolean holdsSteed(CustomData data) {
		if (data == null) return false;
		return data.copyTag()
				.getCompound(STORED_ENTITY_DATA_TAG)
				.map(tag -> !tag.isEmpty())
				.orElse(false);
	}

	/**
	 * Handles right-click interaction with living entities to store a steed.
	 * <p>
	 * Validates entity state and configuration rules before delegating to
	 * {@link #storeTheSteed}. Runs server-side only.
	 */
	@Override
	public InteractionResult interactLivingEntity(ItemStack itemStackIn,
			Player player, LivingEntity entity, InteractionHand hand) {

		MyUtility.debugMsg(1, "Horse Pouch Trying to store a steed.");

		Level level = player.level();
		if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer))
			return InteractionResult.SUCCESS;

		ItemStack stackInHand = player.getItemInHand(hand);

		if (!canStoreHorse(stackInHand, player, entity))
			return InteractionResult.CONSUME;

		MyUtility.debugMsg(1, "Horse Pouch actually Storing Horse");
		storeTheSteed(serverPlayer, stackInHand, hand, (AbstractHorse) entity);

		return InteractionResult.CONSUME;
	}

	/**
	 * Validates whether the given entity may be stored in the pouch.
	 * <p>
	 * Enforces tame state, ownership, saddle requirements, and pouch emptiness.
	 */
	private boolean canStoreHorse(ItemStack stackInHand,
			Player player, LivingEntity entity) {

		if (!(entity instanceof AbstractHorse targetHorse)) return false;
		if (!targetHorse.isTamed()) return false;

		if (MyConfig.isMustBeOwner()) {
			if (targetHorse.getOwner() == null
					|| !player.getUUID().equals(targetHorse.getOwner().getUUID()))
				return false;
		}

		if (MyConfig.isMustBeSaddled() && !targetHorse.isSaddled())
			return false;

		if (!stackInHand.is(this)) return false;
		if (holdsSteed(stackInHand.get(DataComponents.CUSTOM_DATA))) return false;

		return true;
	}

	/**
	 * Serializes a steed into a single pouch removed from the hand stack.
	 * <p>
	 * Handles passenger ejection, inventory merging, entity removal,
	 * and overflow-safe dropping. Creative mode does not consume items.
	 */
	private void storeTheSteed(ServerPlayer player,
			ItemStack oldstackInHand, InteractionHand hand,
			AbstractHorse steed) {

		ItemStack stackInHand = player.getItemInHand(hand);
		if (stackInHand.isEmpty()) return;

		steed.ejectPassengers();

		ItemStack pouchToUse = stackInHand.split(1);
		player.setItemInHand(hand,
				stackInHand.isEmpty() ? ItemStack.EMPTY : stackInHand);

		CompoundTag entityDataTag =
				steed.serializeNBT(steed.registryAccess());
		entityDataTag.remove("Pos");
		entityDataTag.remove("UUID");
		entityDataTag.putString("id",
				EntityType.getKey(steed.getType()).toString());
		
		CustomData.update(DataComponents.CUSTOM_DATA, pouchToUse,
				t -> t.put(STORED_ENTITY_DATA_TAG, entityDataTag));

		if (!player.getInventory().add(pouchToUse))
			player.drop(pouchToUse, false);

		steed.remove(RemovalReason.DISCARDED);

		player.level().playSound(null, player.blockPosition(),
				SoundEvents.HORSE_ARMOR.get(),
				SoundSource.PLAYERS, 1.0F, 1.0F);
	}

	/**
	 * Spawns a new entity using previously serialized NBT data.
	 * <p>
	 * Applies custom entity data safely and inserts the entity into the world.
	 */
	private void restoreTheSteed(Level level, BlockPos blockpos1,
			CompoundTag entityData, EntityType<?> entityType) {

		Entity newEntity = entityType.create((ServerLevel) level,
				null, blockpos1,
				EntitySpawnReason.MOB_SUMMONED, false, false);

		if (newEntity != null) {
			TypedEntityData<EntityType<?>> typedData =
					TypedEntityData.of(entityType, entityData);
			EntityType.updateCustomEntityTag(level, null,
					newEntity, typedData);
			level.addFreshEntity(newEntity);
		}
	}

	/** Restores a stored steed at the player's position. */
	@Override
	public InteractionResult use(Level level,
			Player player, InteractionHand hand) {

		if (level.isClientSide()
				|| !(player instanceof ServerPlayer serverPlayer))
			return InteractionResult.CONSUME;

		return restoreSteed(serverPlayer,
				player.getItemInHand(hand),
				hand,
				player.blockPosition(),
				"item.horsepouch.horse_pouch.restorewhereyouare");
	}

	/** Restores a stored steed at the targeted block position. */
	@Override
	public InteractionResult useOn(UseOnContext iuc) {

		Level level = iuc.getLevel();
		Player player = iuc.getPlayer();
		InteractionHand hand = iuc.getHand();

		if (level.isClientSide()
				|| !(player instanceof ServerPlayer serverPlayer))
			return InteractionResult.CONSUME;

		BlockPos restorePos = getRestorePos(level,
				iuc.getClickedPos(),
				iuc.getClickedFace(),
				level.getBlockState(iuc.getClickedPos()));

		return restoreSteed(serverPlayer,
				player.getItemInHand(hand),
				hand,
				restorePos,
				"item.horsepouch.horse_pouch.restorenearby");
	}

	/**
	 * Restores a steed from the pouch and returns an empty pouch to inventory.
	 * <p>
	 * Converts the used pouch into a single empty pouch, reinserts it safely,
	 * or drops it if inventory insertion fails.
	 */
	private InteractionResult restoreSteed(ServerPlayer player,
			ItemStack pouch, InteractionHand hand,
			BlockPos pos, String successMessage) {

		CustomData data = pouch.get(DataComponents.CUSTOM_DATA);
		if (!holdsSteed(data)) return InteractionResult.CONSUME;

		CompoundTag entityData =
				data.copyTag().getCompound(STORED_ENTITY_DATA_TAG).orElse(null);
		if (entityData == null || !entityData.contains("id"))
			return InteractionResult.CONSUME;

		EntityType<?> entityType =
				EntityType.byString(entityData.getString("id").get())
						.orElse(null);
		if (entityType == null)
			return InteractionResult.CONSUME;

		restoreTheSteed(player.level(), pos, entityData, entityType);
		mergeEmptyHorsePouch(player, pouch, hand);

		player.sendSystemMessage(
				Component.translatable(successMessage)
						.withStyle(ChatFormatting.DARK_GREEN));

		return InteractionResult.CONSUME;
	}

	/**
	 * Converts a consumed filled pouch into an empty pouch and reinserts it safely.
	 * <p>
	 * Prevents silent loss when stacks are full by explicitly re-adding or dropping.
	 */
	private void mergeEmptyHorsePouch(ServerPlayer player,
			ItemStack pouch, InteractionHand hand) {

		player.setItemInHand(hand, ItemStack.EMPTY);

		emptyTheHorsePouch(pouch);
		pouch.setCount(1);

		if (!player.getInventory().add(pouch))
			player.drop(pouch, true);
	}
}
