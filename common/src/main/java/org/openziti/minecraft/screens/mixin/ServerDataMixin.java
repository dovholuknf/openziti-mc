package org.openziti.minecraft.screens.mixin;

import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.openziti.minecraft.compat.Nbt;
import org.openziti.minecraft.net.Network;
import org.openziti.minecraft.net.NetworkHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Saves each server's network in servers.dat, as keys vanilla ignores. */
@Mixin(ServerData.class)
public abstract class ServerDataMixin implements NetworkHolder {

    @Unique private Network openziti$network;
    @Unique private String openziti$identity;
    @Unique private volatile String openziti$pingNote;

    @Override public Network openziti$network() { return openziti$network; }
    @Override public void openziti$setNetwork(Network network) { openziti$network = network; }
    @Override public String openziti$identity() { return openziti$identity; }
    @Override public void openziti$setIdentity(String identity) { openziti$identity = identity; }
    @Override public String openziti$pingNote() { return openziti$pingNote; }
    @Override public void openziti$setPingNote(String note) { openziti$pingNote = note; }

    @Inject(method = "write", at = @At("RETURN"))
    private void openziti$write(CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag tag = cir.getReturnValue();
        if (openziti$network != null) tag.putString(NBT_NETWORK, openziti$network.id);
        if (openziti$identity != null && !openziti$identity.isBlank()) tag.putString(NBT_IDENTITY, openziti$identity);
    }

    @Inject(method = "read", at = @At("RETURN"))
    private static void openziti$read(CompoundTag tag, CallbackInfoReturnable<ServerData> cir) {
        NetworkHolder h = (NetworkHolder) cir.getReturnValue();
        if (tag.contains(NBT_NETWORK)) h.openziti$setNetwork(Network.fromId(Nbt.getString(tag, NBT_NETWORK)));
        if (tag.contains(NBT_IDENTITY)) h.openziti$setIdentity(Nbt.getString(tag, NBT_IDENTITY));
    }

    @Inject(method = "copyFrom", at = @At("TAIL"))
    private void openziti$copyFrom(ServerData other, CallbackInfo ci) {
        NetworkHolder o = (NetworkHolder) other;
        openziti$network = o.openziti$network();
        openziti$identity = o.openziti$identity();
    }
}
