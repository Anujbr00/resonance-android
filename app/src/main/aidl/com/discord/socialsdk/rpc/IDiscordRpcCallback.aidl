// Binder contract exposed by Discord's Android Social SDK RPC service.
// Mirrored from the MIT-licensed antisocialcord-kt project; see docs/DISCORD_RPC.md.
package com.discord.socialsdk.rpc;

interface IDiscordRpcCallback {
    void onFrame(String frame);

    void onClose(int code, String reason);
}
