package com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The opening of a gateway: usually a vertical rectangle of {@code width × height} air blocks, framed by
 * gateway frame blocks. {@code min} is the lowest interior block; the opening spans {@code axis}
 * horizontally and Y vertically. The surface is the plane through the middle of the interior blocks.
 * A gateway can be entered from either side.
 *
 * <p>End portals lie flat: their axis is Y, {@code width} goes along X and {@code height} along Z, and the
 * surface is where vanilla draws it.
 */
public record GatewayFrame(ResourceKey<Level> dimension, BlockPos min, Direction.Axis axis, int width, int height, Kind kind) {
    public static final int MAX_SIZE = 21;
    /** Height of an End portal's surface in its block, as vanilla draws it. */
    private static final double END_SURFACE = 0.75;

    public enum Kind {
        /** Framed by gateway frame blocks, empty inside. */
        GATEWAY,
        /** A lit Nether portal: framed by obsidian, with portal blocks in the opening. */
        NETHER,
        /** The nine blocks of a lit End portal. */
        END,
        /** Where an End portal leads: a place in the air with no blocks, and no way back. */
        END_EXIT
    }

    public static final StreamCodec<ByteBuf, GatewayFrame> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), GatewayFrame::dimension,
            BlockPos.STREAM_CODEC, GatewayFrame::min,
            ByteBufCodecs.idMapper(i -> Direction.Axis.values()[i], Direction.Axis::ordinal), GatewayFrame::axis,
            ByteBufCodecs.VAR_INT, GatewayFrame::width,
            ByteBufCodecs.VAR_INT, GatewayFrame::height,
            ByteBufCodecs.idMapper(i -> Kind.values()[i], Kind::ordinal), GatewayFrame::kind,
            GatewayFrame::new);

    public GatewayFrame {
        if ((axis == Direction.Axis.Y) != (kind == Kind.END || kind == Kind.END_EXIT)) {
            throw new IllegalArgumentException("End portals lie flat, all others stand");
        }
        if (width < 1 || height < 2 || width > MAX_SIZE || height > MAX_SIZE) {
            throw new IllegalArgumentException("Bad gateway size " + width + "x" + height);
        }
    }

    public GatewayFrame(ResourceKey<Level> dimension, BlockPos min, Direction.Axis axis, int width, int height) {
        this(dimension, min, axis, width, height, Kind.GATEWAY);
    }

    public boolean nether() {
        return kind == Kind.NETHER;
    }

    /** Vanilla's portal blocks are in the opening. */
    public boolean hasPortalBlocks() {
        return kind == Kind.NETHER || kind == Kind.END;
    }

    /** Whether one can go in here; an {@link Kind#END_EXIT} is only arrived at. */
    public boolean isEntrance() {
        return kind != Kind.END_EXIT;
    }

    private boolean flat() {
        return axis == Direction.Axis.Y;
    }

    /** Whether {@code pos} is in the opening. */
    public boolean contains(BlockPos pos) {
        if (flat()) {
            int x = pos.getX() - min.getX();
            int z = pos.getZ() - min.getZ();
            return pos.getY() == min.getY() && x >= 0 && x < width && z >= 0 && z < height;
        }
        int along = axis == Direction.Axis.X ? pos.getX() - min.getX() : pos.getZ() - min.getZ();
        int across = axis == Direction.Axis.X ? pos.getZ() - min.getZ() : pos.getX() - min.getX();
        int up = pos.getY() - min.getY();
        return across == 0 && along >= 0 && along < width && up >= 0 && up < height;
    }

    /** Whether a block of the {@link #border} is one of its corners. */
    public boolean isCorner(BlockPos pos) {
        int along = axis == Direction.Axis.X ? pos.getX() - min.getX() : pos.getZ() - min.getZ();
        int up = pos.getY() - min.getY();
        return (along == -1 || along == width) && (up == -1 || up == height);
    }

    /** Horizontal unit vector along the opening. */
    public Vec3 right() {
        return axis == Direction.Axis.Z ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
    }

    /** Unit vector along {@link #height}. */
    public Vec3 up() {
        return flat() ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
    }

    /** One of the two faces of the surface (the other is its negation). */
    public Vec3 normal() {
        if (flat()) {
            return new Vec3(0, 1, 0);
        }
        return axis == Direction.Axis.X ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
    }

    public Vec3 center() {
        if (flat()) {
            return new Vec3(min.getX() + width / 2.0, min.getY() + END_SURFACE, min.getZ() + height / 2.0);
        }
        return axis == Direction.Axis.X
                ? new Vec3(min.getX() + width / 2.0, min.getY() + height / 2.0, min.getZ() + 0.5)
                : new Vec3(min.getX() + 0.5, min.getY() + height / 2.0, min.getZ() + width / 2.0);
    }

    /**
     * Where the way from {@code from} to {@code to} goes through the opening, or null.
     *
     * @param height how much of the entity above its feet has to fit under the top; 0 for a point
     */
    @Nullable
    public Vec3 crossing(Vec3 from, Vec3 to, double height) {
        Vec3 center = center();
        Vec3 normal = normal();
        double d0 = from.subtract(center).dot(normal);
        double d1 = to.subtract(center).dot(normal);
        if (d0 == 0.0 || Math.signum(d0) == Math.signum(d1)) {
            return null;
        }
        Vec3 hit = from.add(to.subtract(from).scale(d0 / (d0 - d1)));
        if (Math.abs(hit.subtract(center).dot(right())) > width / 2.0) {
            return null;
        }
        boolean inside = flat() ? Math.abs(hit.z - center.z) <= this.height / 2.0
                : hit.y >= min.getY() - (height > 0.0 ? 0.5 : 0.0) && hit.y + height <= min.getY() + this.height + 0.01;
        return inside ? hit : null;
    }

    public boolean sameSize(GatewayFrame other) {
        return width == other.width && height == other.height;
    }

    public List<BlockPos> interior() {
        List<BlockPos> list = new ArrayList<>(width * height);
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        for (int u = 0; u < width; u++) {
            for (int v = 0; v < height; v++) {
                list.add(flat() ? min.offset(u, 0, v) : min.relative(along, u).above(v));
            }
        }
        return list;
    }

    /** The frame ring around the interior, corners included. None for End portals: they last without it. */
    public List<BlockPos> border() {
        if (flat()) {
            return List.of();
        }
        List<BlockPos> list = new ArrayList<>(2 * (width + height) + 4);
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        for (int u = -1; u <= width; u++) {
            for (int v = -1; v <= height; v++) {
                if (u == -1 || v == -1 || u == width || v == height) {
                    list.add(min.relative(along, u).above(v));
                }
            }
        }
        return list;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("dimension", dimension.location().toString());
        tag.put("min", NbtUtils.writeBlockPos(min));
        tag.putString("axis", axis.getName());
        tag.putInt("width", width);
        tag.putInt("height", height);
        tag.putString("kind", kind.name());
        return tag;
    }

    public static Optional<GatewayFrame> load(CompoundTag tag) {
        try {
            ResourceLocation dimension = ResourceLocation.parse(tag.getString("dimension"));
            Optional<BlockPos> min = NbtUtils.readBlockPos(tag, "min");
            Direction.Axis axis = Direction.Axis.byName(tag.getString("axis"));
            Kind kind = tag.contains("kind") ? Kind.valueOf(tag.getString("kind"))
                    : tag.getBoolean("nether") ? Kind.NETHER : Kind.GATEWAY; // saved before there were End portals
            if (min.isEmpty() || axis == null) {
                return Optional.empty();
            }
            return Optional.of(new GatewayFrame(ResourceKey.create(Registries.DIMENSION, dimension), min.get(), axis,
                    tag.getInt("width"), tag.getInt("height"), kind));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
