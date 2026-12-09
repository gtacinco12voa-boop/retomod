package com.example.examplemod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@Mod(ExampleMod.MODID)
@EventBusSubscriber(modid = ExampleMod.MODID)
public class ExampleMod {

    public static final String MODID = "examplemod";
    public static final Logger LOGGER = LogUtils.getLogger();

    // ---- Ajustes (20 ticks = 1 segundo) ----
    private static final int ESPERA_TICKS = 20 * 20;      // tiempo hasta que aparece el reto
    private static final int DURACION_RETO_TICKS = 60 * 20; // tiempo para completarlo
    private static final int TRONCOS_NECESARIOS = 5;       // el reto: tener 5 troncos

    private static final Map<UUID, Estado> ESTADOS = new HashMap<>();

    private static class Estado {
        boolean activo = false;
        int ticks = 0;
    }

    public ExampleMod(IEventBus modBus) {
    }

    @SubscribeEvent
    public static void alTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isAlive() || player.isSpectator()) return;

        Estado estado = ESTADOS.computeIfAbsent(player.getUUID(), id -> new Estado());
        estado.ticks++;

        if (!estado.activo) {
            if (estado.ticks >= ESPERA_TICKS) {
                estado.activo = true;
                estado.ticks = 0;
                mostrarTitulo(player,
                        Component.literal("¡Completa el reto!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                        Component.literal("Consigue " + TRONCOS_NECESARIOS + " troncos en "
                                + (DURACION_RETO_TICKS / 20) + " segundos").withStyle(ChatFormatting.YELLOW));
            }
        } else {
            if (contarTroncos(player) >= TRONCOS_NECESARIOS) {
                darRecompensa(player);
                estado.activo = false;
                estado.ticks = 0;
            } else if (estado.ticks >= DURACION_RETO_TICKS) {
                castigo(player);
                estado.activo = false;
                estado.ticks = 0;
            }
        }
    }

    @SubscribeEvent
    public static void alSalir(PlayerEvent.PlayerLoggedOutEvent event) {
        ESTADOS.remove(event.getEntity().getUUID());
    }

    private static int contarTroncos(ServerPlayer player) {
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(ItemTags.LOGS)) total += stack.getCount();
        }
        return total;
    }

    private static void darRecompensa(ServerPlayer player) {
        ItemStack premio;
        if (player.getRandom().nextBoolean()) {
            premio = new ItemStack(Items.DIAMOND, 5);
        } else {
            var enchantments = player.serverLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            premio = EnchantedBookItem.createForEnchantment(
                    new EnchantmentInstance(enchantments.getHolderOrThrow(Enchantments.MENDING), 1));
        }
        player.getInventory().placeItemBackInInventory(premio);
        mostrarTitulo(player,
                Component.literal("¡Reto completado!").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD),
                Component.literal("Has recibido tu recompensa").withStyle(ChatFormatting.GRAY));
    }

    private static void castigo(ServerPlayer player) {
        ServerLevel level = player.serverLevel();

        // Zona en el cielo, a 16 bloques de distancia
        int cx = player.getBlockX() + 16;
        int cz = player.getBlockZ();
        int cy = Math.min(player.getBlockY() + 40, level.getMaxBuildHeight() - 10);

        // Piscina de lava 11x11 con una plataforma de piedra 3x3 en el centro
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                boolean centro = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                level.setBlockAndUpdate(new BlockPos(cx + dx, cy - 1, cz + dz),
                        centro ? Blocks.STONE.defaultBlockState() : Blocks.LAVA.defaultBlockState());
                // Limpiar el aire encima
                level.setBlockAndUpdate(new BlockPos(cx + dx, cy, cz + dz), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(new BlockPos(cx + dx, cy + 1, cz + dz), Blocks.AIR.defaultBlockState());
            }
        }

        player.teleportTo(cx + 0.5, cy, cz + 0.5);
        player.resetFallDistance();
        mostrarTitulo(player,
                Component.literal("¡Reto fallido!").withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD),
                Component.literal("Intenta salir de la lava...").withStyle(ChatFormatting.GOLD));
    }

    private static void mostrarTitulo(ServerPlayer player, Component titulo, Component subtitulo) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 70, 20));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitulo));
        player.connection.send(new ClientboundSetTitleTextPacket(titulo));
    }
}
