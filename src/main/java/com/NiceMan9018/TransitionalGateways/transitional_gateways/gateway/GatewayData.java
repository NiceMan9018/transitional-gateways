package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Every linked gateway of a world, saved with the Overworld's data. Gateways always come in pairs:
 * removing one removes its partner. A position index per dimension (frame ring and interior) makes
 * the block-change hook one hash lookup. Server thread only.
 */
public final class GatewayData extends SavedData {
    private static final String NAME = "transitional_gateways";
    private static final SavedData.Factory<GatewayData> FACTORY = new SavedData.Factory<>(GatewayData::new, GatewayData::load);

    /** One end of a pair. */
    public record Gateway(UUID id, GatewayFrame frame, UUID partner) {
    }

    private final Map<UUID, Gateway> gateways = new LinkedHashMap<>();
    private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<Gateway>> index = new HashMap<>();
    /** Nether and End portals a player wants to stay as they are. */
    private final Set<GatewayFrame> plain = new HashSet<>();
    /** Bumped on every change, so per-player sync can tell when to resend. */
    private int revision;

    public static GatewayData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public int revision() {
        return revision;
    }

    public Collection<Gateway> all() {
        return gateways.values();
    }

    @Nullable
    public Gateway get(UUID id) {
        return gateways.get(id);
    }

    @Nullable
    public Gateway partnerOf(Gateway gateway) {
        return gateways.get(gateway.partner());
    }

    /** The gateway whose frame ring or opening contains {@code pos}, if any. */
    @Nullable
    public Gateway at(ResourceKey<Level> dimension, BlockPos pos) {
        Long2ObjectOpenHashMap<Gateway> map = index.get(dimension);
        return map == null ? null : map.get(pos.asLong());
    }

    public boolean hasGatewaysIn(ResourceKey<Level> dimension) {
        Long2ObjectOpenHashMap<Gateway> map = index.get(dimension);
        return map != null && !map.isEmpty();
    }

    /** The gateways one can enter in a dimension. */
    public List<Gateway> in(ResourceKey<Level> dimension) {
        List<Gateway> list = new ArrayList<>();
        for (Gateway gateway : gateways.values()) {
            if (gateway.frame().dimension() == dimension && gateway.frame().isEntrance()) {
                list.add(gateway);
            }
        }
        return list;
    }

    /** Links two openings of equal size. Returns the first end. */
    public Gateway link(GatewayFrame a, GatewayFrame b) {
        if (!a.sameSize(b)) {
            throw new IllegalArgumentException("Gateways must be the same size");
        }
        UUID idA = UUID.randomUUID();
        UUID idB = UUID.randomUUID();
        Gateway gatewayA = new Gateway(idA, a, idB);
        Gateway gatewayB = new Gateway(idB, b, idA);
        add(gatewayA);
        add(gatewayB);
        changed();
        return gatewayA;
    }

    /** Removes a gateway and its partner. */
    public void remove(Gateway gateway) {
        unindex(gateways.remove(gateway.id()));
        unindex(gateways.remove(gateway.partner()));
        changed();
    }

    public void keepPlain(GatewayFrame portal) {
        if (plain.add(portal)) {
            setDirty();
        }
    }

    public boolean isPlain(GatewayFrame portal) {
        return plain.contains(portal);
    }

    /** The portal block there is gone; lit again, it counts as a new portal. */
    public void portalGone(ResourceKey<Level> dimension, BlockPos pos) {
        if (!plain.isEmpty() && plain.removeIf(portal -> portal.dimension() == dimension && portal.contains(pos))) {
            setDirty();
        }
    }

    private void changed() {
        revision++;
        setDirty();
    }

    private void add(Gateway gateway) {
        gateways.put(gateway.id(), gateway);
        if (!gateway.frame().isEntrance()) {
            return; // no blocks of its own, and any number of portals lead there
        }
        Long2ObjectOpenHashMap<Gateway> map = index.computeIfAbsent(gateway.frame().dimension(), k -> new Long2ObjectOpenHashMap<>());
        for (BlockPos pos : gateway.frame().border()) {
            map.put(pos.asLong(), gateway);
        }
        for (BlockPos pos : gateway.frame().interior()) {
            map.put(pos.asLong(), gateway);
        }
    }

    private void unindex(@Nullable Gateway gateway) {
        if (gateway == null) {
            return;
        }
        Long2ObjectOpenHashMap<Gateway> map = index.get(gateway.frame().dimension());
        if (map != null) {
            for (BlockPos pos : gateway.frame().border()) {
                map.remove(pos.asLong(), gateway);
            }
            for (BlockPos pos : gateway.frame().interior()) {
                map.remove(pos.asLong(), gateway);
            }
        }
    }

    // ------------------------------------------------------------------ persistence

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Gateway gateway : gateways.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", gateway.id());
            entry.putUUID("partner", gateway.partner());
            entry.put("frame", gateway.frame().save());
            list.add(entry);
        }
        tag.put("gateways", list);
        ListTag kept = new ListTag();
        plain.forEach(portal -> kept.add(portal.save()));
        tag.put("plain_portals", kept);
        return tag;
    }

    private static GatewayData load(CompoundTag tag, HolderLookup.Provider registries) {
        GatewayData data = new GatewayData();
        ListTag list = tag.getList("gateways", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            GatewayFrame.load(entry.getCompound("frame")).ifPresent(frame ->
                    data.add(new Gateway(entry.getUUID("id"), frame, entry.getUUID("partner"))));
        }
        ListTag kept = tag.getList("plain_portals", Tag.TAG_COMPOUND);
        for (int i = 0; i < kept.size(); i++) {
            GatewayFrame.load(kept.getCompound(i)).ifPresent(data.plain::add);
        }
        // Drop half pairs (a partner that failed to load).
        for (Gateway gateway : List.copyOf(data.gateways.values())) {
            if (!data.gateways.containsKey(gateway.partner())) {
                data.unindex(data.gateways.remove(gateway.id()));
            }
        }
        return data;
    }
}
