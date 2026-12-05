// Binder contract exposed by Discord's Android Social SDK RPC service.
// Mirrored from the MIT-licensed antisocialcord-kt project; see docs/DISCORD_RPC.md.
package com.discord.socialsdk.rpc;

interface IDiscordRpcConnection {
    void sendFrame(String frame);

    void disconnect();
}
