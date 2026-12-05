// Binder contract exposed by Discord's Android Social SDK RPC service.
// Mirrored from the MIT-licensed antisocialcord-kt project; see docs/DISCORD_RPC.md.
package com.discord.socialsdk.rpc;

import com.discord.socialsdk.rpc.IDiscordRpcCallback;
import com.discord.socialsdk.rpc.IDiscordRpcConnection;

interface IDiscordRpcService {
    IDiscordRpcConnection connect(long applicationId, String version, IDiscordRpcCallback callback);
}
