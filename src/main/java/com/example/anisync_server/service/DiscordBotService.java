package com.example.anisync_server.service;

import com.example.anisync_server.manager.RoomManager;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
public class DiscordBotService extends ListenerAdapter {

    private static final String SITE_URL = "https://anisync-server-ls1e.onrender.com";

    private final RoomManager roomManager;

    @Value("${discord.bot.token:}")
    private String botToken;

    @Value("${discord.bot.guild-id:}")
    private String guildId;

    private JDA jda;

    public DiscordBotService(RoomManager roomManager) {
        this.roomManager = roomManager;
    }

    @PostConstruct
    public void startBot() {
        if (botToken == null || botToken.isBlank()) {
            System.out.println("[DiscordBot] 尚未設定 DISCORD_BOT_TOKEN，略過啟動 Discord Bot");
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                jda = JDABuilder.createLight(botToken.trim(), Collections.emptyList())
                        .setActivity(Activity.watching("AniSync 虛擬放映室"))
                        .addEventListeners(this)
                        .build();
                System.out.println("[DiscordBot] 正在連線至 Discord Gateway...");
            } catch (Exception e) {
                System.err.println("[DiscordBot] 啟動失敗: " + e.getMessage());
            }
        });
    }

    @PreDestroy
    public void stopBot() {
        if (jda != null) {
            jda.shutdownNow();
        }
    }

    @Override
    public void onReady(ReadyEvent event) {
        SlashCommandData roomsCmd = Commands.slash("rooms", "查詢目前線上放映室狀態、人數與播放片單")
                .addOption(OptionType.STRING, "room_id", "指定放映室房號（例如 1101，選填）", false);

        if (guildId != null && !guildId.isBlank()) {
            Guild guild = event.getJDA().getGuildById(guildId.trim());
            if (guild != null) {
                guild.updateCommands().addCommands(roomsCmd).queue(
                        ok -> System.out.println("[DiscordBot] 已即時註冊伺服器指令 /rooms（Guild: " + guild.getName() + "）"),
                        err -> System.err.println("[DiscordBot] 註冊伺服器指令失敗: " + err.getMessage())
                );
                return;
            }
        }

        event.getJDA().updateCommands().addCommands(roomsCmd).queue(
                ok -> System.out.println("[DiscordBot] 已註冊全域指令 /rooms（可能需等待數分鐘同步）"),
                err -> System.err.println("[DiscordBot] 註冊全域指令失敗: " + err.getMessage())
        );
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        if (!"rooms".equals(event.getName())) {
            return;
        }

        OptionMapping roomOpt = event.getOption("room_id");
        if (roomOpt != null && !roomOpt.getAsString().isBlank()) {
            replySingleRoom(event, roomOpt.getAsString().trim());
            return;
        }

        List<String> activeRoomIds = roomManager.getActiveRoomIds();
        EmbedBuilder eb = new EmbedBuilder();
        eb.setTitle("🎬 AniSync 線上放映室即時看板");
        eb.setColor(0x6366F1);

        if (activeRoomIds.isEmpty()) {
            eb.setDescription("目前沒有正在開播的放映室，快進入大廳成為第一位開房主吧！\n🔗 [立即前往放映室](" + SITE_URL + ")");
        } else {
            eb.setDescription("目前共有 **" + activeRoomIds.size() + "** 間放映室熱映中：\n🔗 [點我選擇放映室加入](" + SITE_URL + ")");
            int limit = Math.min(activeRoomIds.size(), 15);
            for (int i = 0; i < limit; i++) {
                String rid = activeRoomIds.get(i);
                int count = roomManager.getOnlineCount(rid);
                List<String> users = roomManager.getUserList(rid);
                RoomManager.RoomVideoState video = roomManager.getRoomVideo(rid);
                String userText = (users == null || users.isEmpty()) ? "無" : String.join("、", users);
                String safeTitle = (video.getTitle() == null || video.getTitle().isBlank()) ? "預設影片" : video.getTitle();
                String fieldVal = "🎞️ 片單：" + safeTitle + "\n👥 在線同好：" + userText;
                if (fieldVal.length() > 1020) fieldVal = fieldVal.substring(0, 1017) + "...";

                eb.addField(
                        "📍 放映室 " + rid + "（" + count + " / " + CinemaAvatarService.MAX_SEATS + " 人）",
                        fieldVal,
                        false
                );
            }
        }

        eb.setFooter("AniSync Bot ｜ 輸入 /rooms room_id:房號 可查詢指定房間");
        event.replyEmbeds(eb.build()).queue();
    }

    private void replySingleRoom(SlashCommandInteractionEvent event, String roomId) {
        int count = roomManager.getOnlineCount(roomId);
        List<String> users = roomManager.getUserList(roomId);
        RoomManager.RoomVideoState video = roomManager.getRoomVideo(roomId);

        EmbedBuilder eb = new EmbedBuilder();
        eb.setTitle("📍 放映室 " + roomId + " 即時狀態");
        eb.setColor(count > 0 ? 0x10B981 : 0x64748B);

        if (count == 0) {
            eb.setDescription("目前 **放映室 " + roomId + "** 無人在線（0 / " + CinemaAvatarService.MAX_SEATS + " 人），可直接進房開播！\n🔗 [立即前往](" + SITE_URL + ")");
        } else {
            String safeTitle = (video.getTitle() == null || video.getTitle().isBlank()) ? "預設影片" : video.getTitle();
            if (safeTitle.length() > 1020) safeTitle = safeTitle.substring(0, 1017) + "...";
            String safeUsers = (users == null || users.isEmpty()) ? "無" : String.join("、", users);
            if (safeUsers.length() > 1020) safeUsers = safeUsers.substring(0, 1017) + "...";

            eb.addField("👥 在線人數", count + " / " + CinemaAvatarService.MAX_SEATS + " 人", true);
            eb.addField("🎞️ 當前片單", safeTitle, true);
            eb.addField("🙋 同好名單", safeUsers, false);
            eb.addField("🔗 進房連結", "[點我加入放映室](" + SITE_URL + ")", false);
        }

        eb.setFooter("AniSync 3D 虛擬放映室");
        event.replyEmbeds(eb.build()).queue();
    }
}
