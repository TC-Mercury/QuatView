package com.mercury.quatview.network;

import com.mercury.quatview.QuatView;
import com.mercury.quatview.entity.DroneEntity;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record DroneInputPayload(
        int entityId,
        float forward,
        float strafe,
        float lift,
        float pitch,
        float yaw,
        float roll
) implements CustomPacketPayload {

    public static final Type<DroneInputPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(QuatView.MODID, "drone_input"));

    public static final StreamCodec<ByteBuf, DroneInputPayload> STREAM_CODEC = StreamCodec.of(
            (buf, msg) -> {
                buf.writeInt(msg.entityId);
                buf.writeFloat(msg.forward);
                buf.writeFloat(msg.strafe);
                buf.writeFloat(msg.lift);
                buf.writeFloat(msg.pitch);
                buf.writeFloat(msg.yaw);
                buf.writeFloat(msg.roll);
            },
            buf -> new DroneInputPayload(
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat()
            )
    );

    private static final double MAX_CONTROL_DIST_SQR = 256.0 * 256.0;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(DroneInputPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Player player = context.player();
            if (player == null)
                return;

            Entity entity = player.level().getEntity(payload.entityId());
            if (entity instanceof DroneEntity drone && drone.distanceToSqr(player) <= MAX_CONTROL_DIST_SQR) {
                drone.setControlInputs(
                        payload.forward(),
                        payload.strafe(),
                        payload.lift(),
                        payload.pitch(),
                        payload.yaw(),
                        payload.roll()
                );
            }
        });
    }
}