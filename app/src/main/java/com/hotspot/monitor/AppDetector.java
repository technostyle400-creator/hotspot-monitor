package com.hotspot.monitor;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Alan adından ve User-Agent'tan hangi uygulamanın kullanıldığını tahmin eder. */
public final class AppDetector {
    private AppDetector() {}

    private static final Map<String, String> DOMAINS = new HashMap<>();

    private static void add(String app, String... domains) {
        for (String d : domains) DOMAINS.put(d, app);
    }

    static {
        // Mesajlaşma / sosyal
        add("WhatsApp", "whatsapp.net", "whatsapp.com", "wa.me");
        add("Instagram", "instagram.com", "cdninstagram.com", "ig.me");
        add("Facebook", "facebook.com", "fbcdn.net", "facebook.net", "fb.com", "fbsbx.com", "fb.me");
        add("Messenger", "messenger.com", "m.me");
        add("Threads", "threads.net", "threads.com");
        add("TikTok", "tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokv.us",
                "byteoversea.com", "ibytedtos.com", "ibyteimg.com", "musical.ly", "ttwstatic.com", "tiktokw.us");
        add("X (Twitter)", "twitter.com", "twimg.com", "x.com", "t.co");
        add("Snapchat", "snapchat.com", "sc-cdn.net", "snapkit.com", "snap-dev.net", "snapads.com", "sc-static.net");
        add("Telegram", "telegram.org", "t.me", "telegram.me", "telesco.pe", "tdesktop.com");
        add("Discord", "discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media");
        add("Reddit", "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com");
        add("Pinterest", "pinterest.com", "pinimg.com");
        add("LinkedIn", "linkedin.com", "licdn.com");
        add("Viber", "viber.com");
        add("Signal", "signal.org", "whispersystems.org");
        add("BiP", "bip.com", "bip.ai", "bipmessenger.com");
        add("Tinder", "tinder.com", "gotinder.com");
        add("Bumble", "bumble.com", "bumbcdn.com");
        add("Truecaller", "truecaller.com", "tcell.io");
        add("Skype", "skype.com");
        add("Zoom", "zoom.us", "zoom.com");
        add("Microsoft Teams", "teams.microsoft.com", "teams.live.com");
        add("Ekşi Sözlük", "eksisozluk.com");

        // Video / müzik
        add("YouTube", "youtube.com", "googlevideo.com", "ytimg.com", "youtu.be", "youtube-nocookie.com",
                "youtubei.googleapis.com", "yt3.ggpht.com");
        add("Netflix", "netflix.com", "nflxvideo.net", "nflximg.net", "nflxext.com", "nflxso.net");
        add("Spotify", "spotify.com", "scdn.co", "spotifycdn.com", "pscdn.co", "spotify.map.fastly.net");
        add("Twitch", "twitch.tv", "ttvnw.net", "jtvnw.net");
        add("Prime Video", "primevideo.com", "aiv-cdn.net", "aiv-delivery.net", "amazonvideo.com");
        add("Disney+", "disneyplus.com", "bamgrid.com", "dssott.com", "disney-plus.net");
        add("Exxen", "exxen.com");
        add("BluTV", "blutv.com", "blutv.com.tr");
        add("TOD (beIN)", "todtv.com.tr", "tod.tv", "digiturk.com.tr");
        add("Gain", "gain.tv");
        add("Kick", "kick.com");
        add("Shazam", "shazam.com");
        add("CapCut", "capcut.com", "capcutapi.com");
        add("SoundCloud", "soundcloud.com", "sndcdn.com");
        add("Apple Music", "music.apple.com");

        // Google / Microsoft / Apple
        add("Google Arama", "google.com", "google.com.tr");
        add("Gmail", "mail.google.com", "gmail.com", "inbox.google.com");
        add("Google Haritalar", "maps.google.com", "maps.googleapis.com", "maps.gstatic.com");
        add("Google Drive", "drive.google.com", "docs.google.com", "drive-thirdparty.googleusercontent.com");
        add("Google Play", "play.google.com", "play.googleapis.com", "play-fe.googleapis.com", "android.clients.google.com");
        add("Gemini", "gemini.google.com");
        add("Outlook", "outlook.com", "outlook.live.com", "outlook.office365.com", "hotmail.com");
        add("iCloud", "icloud.com", "icloud-content.com");
        add("App Store", "apps.apple.com", "mzstatic.com", "itunes.apple.com");

        // Yapay zekâ
        add("ChatGPT", "openai.com", "chatgpt.com", "oaiusercontent.com", "oaistatic.com");
        add("Claude", "claude.ai", "anthropic.com");
        add("Copilot", "copilot.microsoft.com");

        // Oyunlar
        add("PUBG Mobile", "pubgmobile.com", "igamecj.com", "gcloudsdk.com", "proximabeta.com");
        add("Free Fire", "freefiremobile.com", "garena.com", "ff.garena.com");
        add("Roblox", "roblox.com", "rbxcdn.com", "rbx.com");
        add("Minecraft", "minecraft.net", "mojang.com", "minecraftservices.com");
        add("Fortnite / Epic", "epicgames.com", "fortnite.com", "epicgames.dev", "unrealengine.com");
        add("Riot (LoL / Valorant)", "riotgames.com", "leagueoflegends.com", "playvalorant.com", "riotcdn.net");
        add("Supercell (Clash / Brawl)", "supercell.com", "clashofclans.com", "brawlstars.com", "supercell.net");
        add("Steam", "steampowered.com", "steamcommunity.com", "steamstatic.com", "steamcontent.com", "steamserver.net");
        add("Call of Duty", "callofduty.com", "activision.com");
        add("Genshin Impact", "hoyoverse.com", "mihoyo.com", "genshinimpact.com");
        add("Candy Crush", "king.com");
        add("Among Us", "innersloth.com");
        add("Subway Surfers", "sybogames.com");
        add("Mobile Legends", "mobilelegends.com", "moonton.com");
        add("8 Ball Pool", "miniclip.com");
        add("Xbox", "xboxlive.com", "xbox.com");
        add("PlayStation", "playstation.com", "playstation.net", "sonyentertainmentnetwork.com");

        // Alışveriş / hizmet (TR)
        add("Trendyol", "trendyol.com", "dsmcdn.com", "trendyol-int.com");
        add("Hepsiburada", "hepsiburada.com", "hepsiburada.net", "hepsiglobal.com");
        add("Amazon", "amazon.com", "amazon.com.tr", "media-amazon.com", "ssl-images-amazon.com");
        add("n11", "n11.com");
        add("Getir", "getir.com");
        add("Yemeksepeti", "yemeksepeti.com", "yemeksepeti.net");
        add("Sahibinden", "sahibinden.com", "shbdn.com");
        add("Letgo / Dolap", "letgo.com", "dolap.com");
        add("Temu", "temu.com", "kwcdn.com");
        add("Shein", "shein.com", "ltwebstatic.com");
        add("AliExpress", "aliexpress.com", "alicdn.com", "aliexpress.ru");
        add("e-Devlet", "turkiye.gov.tr");
        add("Uber", "uber.com");
        add("BiTaksi", "bitaksi.com");
        add("Waze", "waze.com");
        add("Yandex", "yandex.com", "yandex.com.tr", "yandex.net", "yandex.ru");
        add("Duolingo", "duolingo.com");
        add("Wikipedia", "wikipedia.org", "wikimedia.org");

        // Bankalar
        add("Ziraat Bankası", "ziraatbank.com.tr");
        add("Garanti BBVA", "garantibbva.com.tr", "garanti.com.tr");
        add("İş Bankası", "isbank.com.tr");
        add("Akbank", "akbank.com");
        add("Yapı Kredi", "yapikredi.com.tr");
        add("QNB", "qnb.com.tr", "qnbfinansbank.com");
        add("Papara", "papara.com");
    }

    /** Alan adına göre uygulama; bilinmiyorsa null. En uzun eşleşen ek kazanır. */
    public static String fromHost(String host) {
        if (host == null) return null;
        String h = host.toLowerCase();
        while (true) {
            String app = DOMAINS.get(h);
            if (app != null) return app;
            int dot = h.indexOf('.');
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return null; // "com" gibi tek parçaya inme
            h = h.substring(dot + 1);
        }
    }

    private static final String[][] UA_APPS = {
            {"Instagram", "Instagram"},
            {"FBAN", "Facebook"}, {"FB4A", "Facebook"}, {"FBAV", "Facebook"},
            {"WhatsApp", "WhatsApp"},
            {"musical_ly", "TikTok"}, {"TikTok", "TikTok"}, {"trill", "TikTok"}, {"BytedanceWebview", "TikTok"},
            {"Snapchat", "Snapchat"},
            {"Spotify", "Spotify"},
            {"Telegram", "Telegram"},
            {"Netflix", "Netflix"},
            {"com.google.android.youtube", "YouTube"}, {"YouTube", "YouTube"},
            {"Twitter", "X (Twitter)"},
            {"Discord", "Discord"},
            {"Pinterest", "Pinterest"},
            {"LinkedIn", "LinkedIn"},
            {"GSA/", "Google Uygulaması"},
            {"Edg/", "Edge"}, {"EdgA/", "Edge"},
            {"OPR/", "Opera"}, {"OPT/", "Opera"},
            {"SamsungBrowser", "Samsung Internet"},
            {"YaBrowser", "Yandex Browser"},
            {"MiuiBrowser", "Mi Browser"},
            {"Firefox", "Firefox"}, {"FxiOS", "Firefox"},
            {"CriOS", "Chrome"}, {"Chrome", "Chrome"},
            {"Safari", "Safari"},
    };

    /** User-Agent'tan uygulama/tarayıcı; bilinmiyorsa null. */
    public static String fromUserAgent(String ua) {
        if (ua == null || ua.isEmpty()) return null;
        for (String[] p : UA_APPS) if (ua.contains(p[0])) return p[1];
        return null;
    }

    private static final Pattern ANDROID = Pattern.compile("Android ([\\d.]+)(?:; ([^;)]+))?");
    private static final Pattern IOS = Pattern.compile("(iPhone|iPad)[^)]*OS ([\\d_]+)");
    private static final Pattern WIN = Pattern.compile("Windows NT ([\\d.]+)");

    /** User-Agent'tan cihaz/işletim sistemi bilgisi; bulunamazsa null. */
    public static String deviceFromUserAgent(String ua) {
        if (ua == null) return null;
        Matcher m = ANDROID.matcher(ua);
        if (m.find()) {
            String model = m.group(2);
            if (model != null) {
                model = model.replace("Build/", "").trim();
                int b = model.indexOf(" Build");
                if (b > 0) model = model.substring(0, b);
            }
            boolean hasModel = model != null && !model.isEmpty() && !model.equals("K") && !model.startsWith("wv");
            return "Android " + m.group(1) + (hasModel ? " • " + model : "");
        }
        m = IOS.matcher(ua);
        if (m.find()) return m.group(1) + " • iOS " + m.group(2).replace('_', '.');
        m = WIN.matcher(ua);
        if (m.find()) return "Windows";
        if (ua.contains("Macintosh")) return "Mac";
        if (ua.contains("CrOS")) return "Chromebook";
        if (ua.contains("Linux") && ua.contains("X11")) return "Linux";
        return null;
    }
}
