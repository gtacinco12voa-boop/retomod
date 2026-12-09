package com.example.examplemod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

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
import net.minecraft.world.entity.monster.Enemy;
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
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

@Mod(ExampleMod.MODID)
@EventBusSubscriber(modid = ExampleMod.MODID)
public class ExampleMod {

    public static final String MODID = "examplemod";
    public static final Logger LOGGER = LogUtils.getLogger();

    // ---- Ajustes (20 ticks = 1 segundo) ----
    private static final int ESPERA_TICKS = 20 * 20; // tiempo hasta que aparece el siguiente reto

    private enum Tipo { TRONCOS, ADOQUINES, MATAR, CORRER }

    private static final Map<UUID, Estado> ESTADOS = new HashMap<>();

    private static class Estado {
        boolean activo = false;
        int ticks = 0;
        Tipo tipo;
        int objetivo;
        int duracion;
        int progreso;
        double inicioX, inicioZ;
    }

    public ExampleMod(IEventBus modBus) {
    }

    @SubscribeEvent
    public static void alTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.isAlive() || player.isSpectator()) return;

        Estado e = ESTADOS.computeIfAbsent(player.getUUID(), id -> new Estado());
        e.ticks++;

        if (!e.activo) {
            if (e.ticks >= ESPERA_TICKS) {
                iniciarReto(player, e);
            }
            return;
        }

        // Actualizar el progreso
        switch (e.tipo) {
            case TRONCOS -> e.progreso = contar(player, s -> s.is(ItemTags.LOGS));
            case ADOQUINES -> e.progreso = contar(player, s -> s.is(Items.COBBLESTONE));
            case CORRER -> {
                double dx = player.getX() - e.inicioX;
                double dz = player.getZ() - e.inicioZ;
                e.progreso = (int) Math.sqrt(dx * dx + dz * dz);
            }
            case MATAR -> { } // se actualiza en alMorir
        }

        // Mostrar progreso y tiempo restante cada segundo
        if (e.ticks % 20 == 0) {
            int restante = Math.max(0, (e.duracion - e.ticks) / 20);
            player.displayClientMessage(
                    Component.literal("Reto: " + Math.min(e.progreso, e.objetivo) + "/" + e.objetivo
                            + "  |  " + restante + "s").withStyle(ChatFormatting.YELLOW), true);
        }

        if (e.progreso >= e.objetivo) {
            darRecompensa(player);
            e.activo = false;
            e.ticks = 0;
        } else if (e.ticks >= e.duracion) {
            castigo(player);
            e.activo = false;
            e.ticks = 0;
        }
    }

    @SubscribeEvent
    public static void alMorir(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getEntity() instanceof Enemy)) return;
        Estado e = ESTADOS.get(player.getUUID());
        if (e != null && e.activo && e.tipo == Tipo.MATAR) {
            e.progreso++;
        }
    }

    @SubscribeEvent
    public static void alSalir(PlayerEvent.PlayerLoggedOutEvent event) {
        ESTADOS.remove(event.getEntity().getUUID());
    }

    private static void iniciarReto(ServerPlayer player, Estado e) {
        Tipo[] tipos = Tipo.values();
        e.tipo = tipos[player.getRandom().nextInt(tipos.length)];
        e.activo = true;
        e.ticks = 0;
        e.progreso = 0;
        e.inicioX = player.getX();
        e.inicioZ = player.getZ();

        // ---- Dificultad de cada reto (cambia estos números) ----
        switch (e.tipo) {
            case TRONCOS -> { e.objetivo = 10; e.duracion = 45 * 20; }
            case ADOQUINES -> { e.objetivo = 10; e.duracion = 60 * 20; }
            case MATAR -> { e.objetivo = 3; e.duracion = 60 * 20; }
            case CORRER -> { e.objetivo = 80; e.duracion = 25 * 20; }
        }

        int s = e.duracion / 20;
        String texto = switch (e.tipo) {
            case TRONCOS -> "Consigue " + e.objetivo + " troncos en " + s + " segundos";
            case ADOQUINES -> "Consigue " + e.objetivo + " adoquines en " + s + " segundos";
            case MATAR -> "Mata " + e.objetivo + " monstruos en " + s + " segundos";
            case CORRER -> "Aléjate " + e.objetivo + " bloques de aquí en " + s + " segundos";
        };

        mostrarTitulo(player,
                Component.literal("¡Completa el reto!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                Component.literal(texto).withStyle(ChatFormatting.YELLOW));
    }

    private static int contar(ServerPlayer player, Predicate<ItemStack> filtro) {
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (filtro.test(stack)) total += stack.getCount();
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

        // Piscina CERRADA: suelo de piedra, borde de piedra y lava dentro (no se derrama)
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                boolean borde = Math.abs(dx) == 6 || Math.abs(dz) == 6;
                boolean centro = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                BlockPos base = new BlockPos(cx + dx, cy, cz + dz);

                // Suelo debajo de la lava
                level.setBlockAndUpdate(base.below(2), Blocks.STONE.defaultBlockState());
                // Nivel de la lava: borde y plataforma central de piedra, el resto lava
                level.setBlockAndUpdate(base.below(),
                        (borde || centro) ? Blocks.STONE.defaultBlockState() : Blocks.LAVA.defaultBlockState());
                // Nivel del jugador: el borde sube un bloque más, el resto aire
                level.setBlockAndUpdate(base,
                        borde ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(base.above(), Blocks.AIR.defaultBlockState());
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
