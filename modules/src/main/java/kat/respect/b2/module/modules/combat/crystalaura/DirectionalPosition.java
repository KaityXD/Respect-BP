package kat.respect.b2.module.modules.combat.crystalaura;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public class DirectionalPosition {
    private final int x;
    private final int y;
    private final int z;
    private final int facingIndex;

    public DirectionalPosition(int x, int y, int z, int facingIndex) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.facingIndex = facingIndex;
    }

    public DirectionalPosition(BlockPos pos, int facingIndex) {
        this(pos.getX(), pos.getY(), pos.getZ(), facingIndex);
    }

    public DirectionalPosition(BlockPos pos, Direction direction) {
        this(pos.getX(), pos.getY(), pos.getZ(), direction != null ? direction.get3DDataValue() : -1);
    }

    public int getX() {
        return this.x;
    }

    public int getY() {
        return this.y;
    }

    public int getZ() {
        return this.z;
    }

    public int getFacingIndex() {
        return this.facingIndex;
    }

    public Direction getFacing() {
        return this.facingIndex >= 0 && this.facingIndex < Direction.values().length
                ? Direction.from3DDataValue(this.facingIndex)
                : null;
    }

    public BlockPos toBlockPos() {
        return new BlockPos(this.x, this.y, this.z);
    }

    public Vec3 toVec3() {
        return new Vec3(this.x, this.y, this.z);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DirectionalPosition that = (DirectionalPosition) o;
        return this.x == that.x && this.y == that.y && this.z == that.z && this.facingIndex == that.facingIndex;
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.x, this.y, this.z, this.facingIndex);
    }

    @Override
    public String toString() {
        return "DirectionalPosition{x=" + this.x + ", y=" + this.y + ", z=" + this.z + ", facing=" + this.facingIndex + '}';
    }
}
