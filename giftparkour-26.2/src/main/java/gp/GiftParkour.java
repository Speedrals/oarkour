package gp;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class GiftParkour implements ModInitializer {
    private final Properties data = new Properties();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("giftparkour.properties");
    private final Deque<String[]> queue = new ArrayDeque<>(), hits = new ArrayDeque<>();
    private long nextHit = 0;
    private HttpServer http;
    private int level = 0, charges = 0, extra = 0;
    private long ticks = 0, shield = 0, resetIn = 0;
    private boolean running = false, paused = false, punch = true;
    private long now = 0, notifUntil = 0;
    private String notifUser = "", notifGift = "";

    @Override
    public void onInitialize() {
        if (Files.exists(file)) try (var in = Files.newInputStream(file)) { data.load(in); } catch (IOException e) { e.printStackTrace(); }
        ServerLifecycleEvents.SERVER_STARTED.register(this::startHttp);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (http != null) http.stop(0); queue.clear(); hits.clear(); running = false; resetIn = 0; });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);

        CommandRegistrationCallback.EVENT.register((d, access, env) -> d.register(
            Commands.literal("gp").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("set").then(Commands.argument("level", IntegerArgumentType.integer(0, 100)).executes(c -> {
                    int n = IntegerArgumentType.getInteger(c, "level");
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    data.setProperty("cp" + n, p.getX() + "," + p.getY() + "," + p.getZ());
                    save();
                    p.sendSystemMessage(Component.literal("Checkpoint " + n + " disimpan"));
                    return 1;
                })))
                .then(Commands.literal("start").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    level = 0; charges = 0; extra = 0; punch = true; ticks = 0; shield = 0; resetIn = 0; running = true;
                    goTo(p, 0);
                    return 1;
                }))
                .then(Commands.literal("pause").executes(c -> {
                    paused = !paused;
                    c.getSource().getPlayerOrException().sendSystemMessage(Component.literal(paused ? "Aksi dijeda" : "Aksi lanjut"));
                    return 1;
                }))
                .then(Commands.literal("test").then(Commands.argument("aksi", StringArgumentType.word())
                    .executes(c -> { queue.add(new String[]{StringArgumentType.getString(c, "aksi"), "1", "Tes"}); return 1; })
                    .then(Commands.argument("nilai", IntegerArgumentType.integer(1, 100)).executes(c -> {
                        queue.add(new String[]{StringArgumentType.getString(c, "aksi"), "" + IntegerArgumentType.getInteger(c, "nilai"), "Tes"});
                        return 1;
                    }))))));
    }

    /* Hanya menerima dari komputer ini. Header X-Gift mencegah halaman web mengirim aksi. */
    private void startHttp(MinecraftServer server) {
        try {
            http = HttpServer.create(new InetSocketAddress("127.0.0.1", 8765), 0);
            http.createContext("/action", x -> {
                boolean ok = "POST".equals(x.getRequestMethod()) && x.getRequestHeaders().containsKey("X-Gift");
                if (ok) {
                    Map<String, String> q = new HashMap<>();
                    String raw = x.getRequestURI().getRawQuery();
                    if (raw != null) for (String part : raw.split("&")) {
                        String[] kv = part.split("=", 2);
                        if (kv.length == 2) q.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
                    }
                    int n = 1;
                    try { n = Math.max(1, Math.min(100, Integer.parseInt(q.getOrDefault("n", "1")))); } catch (NumberFormatException ignored) { }
                    String[] job = {q.getOrDefault("do", ""), "" + n, q.getOrDefault("by", "Penonton"), q.getOrDefault("gift", "Gift")};
                    server.execute(() -> { if (queue.size() < 500) queue.add(job); });
                }
                x.sendResponseHeaders(ok ? 204 : 403, -1);
                x.close();
            });
            http.start();
        } catch (IOException e) { e.printStackTrace(); }
    }

    private void tick(MinecraftServer server) {
        var players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        ServerPlayer p = players.get(0);
        now++;
        if (!p.isAlive()) return;
        if (shield > 0) {
            shield--;
            if (shield % 5 == 0) p.level().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1, p.getZ(), 4, 0.6, 0.8, 0.6, 0);
        }
        if (resetIn > 0 && --resetIn == 0) {
            level = 0; ticks = 0; running = true;
            goTo(p, 0);
            announce(p, "KENA RESET", SoundEvents.ANVIL_LAND);
        }
        // Angka besar di tengah layar, ganti tiap detik
        if (resetIn > 0 && resetIn % 20 == 0) {
            String bawah = now < notifUntil ? notifUser + "  " + notifGift : "AWAS RESET!";
            showTitle(p, "\u00a7c\u00a7l" + (resetIn / 20), bawah, 0, 25, 0);
            p.level().playSound(null, p.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1f, 1f);
        }
        if (running) {
            ticks++;
            // Naik level otomatis saat checkpoint berikutnya diinjak
            if (p.isInLava()) goTo(p, level);
            if (reached(p, level + 1)) {
                level++;
                announce(p, "LEVEL UP " + level, SoundEvents.PLAYER_LEVELUP);
                if (checkpoint(level + 1) == null) finish(p);
            }
        }
        // Pukulan pertama langsung; berikutnya menyusul 0,4 detik supaya terpental satu per satu
        while (!paused && !queue.isEmpty()) {
            String[] job = queue.poll();
            if (job[0].equals("hit")) hits.add(job); else run(p, job);
        }
        if (!paused && now >= nextHit && !hits.isEmpty()) { run(p, hits.poll()); nextHit = now + 8; }
        if (server.getTickCount() % 2 == 0) {
            String text = "Level " + level + "/100  |  " + time(ticks);
            if (shield > 0) text += "  |  Perisai " + (shield / 20) + "s";
            text += punch ? "  |  Punch ON" : "  |  Punch OFF";
            if (charges > 0) text += "  |  Shield x" + charges;
            if (resetIn > 0) text += "  |  RESET dalam " + ((resetIn + 19) / 20) + "s";
            p.sendOverlayMessage(Component.literal(text));
        }
    }

    private void run(ServerPlayer p, String[] job) {
        String type = job[0];
        int n = Integer.parseInt(job[1]);
        if (type.equals("notif")) {
            notifUser = job[2];
            notifGift = (job.length > 3 ? job[3] : "Gift") + " x" + n;
            notifUntil = now + 60;
            showTitle(p, "\u00a7e" + notifUser, notifGift);
            p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1f, 1.5f);
            return;
        }
        if (type.equals("punch")) {
            punch = !punch;
            announce(p, punch ? "PUNCH ON" : "PUNCH OFF", SoundEvents.PLAYER_LEVELUP);
            return;
        }
        if (type.equals("hit") && !punch) return;
        boolean bad = List.of("hit", "gust", "explode", "nausea", "slow", "jump", "levitate", "down", "reset", "countdown").contains(type);
        if (bad && shield > 0) { p.sendSystemMessage(Component.literal("Perisai menahan " + type + " dari " + job[2])); return; }
        if (bad && charges > 0) {
            charges--;
            announce(p, "DITAHAN! Sisa shield " + charges, SoundEvents.PLAYER_LEVELUP);
            return;
        }
        // Saat level penuh, tiap 2 level naik jadi 1 shield
        if (type.equals("up") && level >= 100) {
            extra += n;
            charges += extra / 2;
            extra %= 2;
            announce(p, "Shield x" + charges, SoundEvents.PLAYER_LEVELUP);
            return;
        }
        Vec3 look = p.getLookAngle();
        double angle = p.getRandom().nextDouble() * Math.PI * 2;
        switch (type) {
            case "hit" -> {
                // dorong berlawanan arah pandang, supaya terasa walau sedang lari
                double power = 0.6 + 0.4 * Math.min(n, 3);
                double yaw = Math.toRadians(p.getYRot());
                push(p, Math.sin(yaw) * power, 0.45, -Math.cos(yaw) * power);
                p.connection.send(new ClientboundHurtAnimationPacket(p));
                p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 1f, 1f);
            }
            case "gust" -> push(p, -look.x, 0.8, -look.z);
            case "explode" -> {
                p.level().sendParticles(ParticleTypes.EXPLOSION, p.getX(), p.getY() + 1, p.getZ(), 3, 0.5, 0.5, 0.5, 0);
                push(p, Math.cos(angle) * 1.2, 0.9, Math.sin(angle) * 1.2);
            }
            // nilai = durasi dalam detik
            case "nausea" -> p.addEffect(new MobEffectInstance(MobEffects.NAUSEA, seconds(n) * 20, 0));
            case "slow" -> p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, seconds(n) * 20, 1));
            case "jump" -> p.addEffect(new MobEffectInstance(MobEffects.JUMP_BOOST, seconds(n) * 20, 1));
            case "levitate" -> p.addEffect(new MobEffectInstance(MobEffects.LEVITATION, seconds(n) * 20, 0));
            case "up", "down" -> {
                int target = Math.max(0, Math.min(100, level + (type.equals("up") ? n : -n)));
                while (target > 0 && checkpoint(target) == null) target--;
                level = target;
                goTo(p, level);
            }
            case "reset" -> { level = 0; goTo(p, 0); }
            case "countdown" -> {
                if (resetIn > 0) return;
                resetIn = n * 20L;
                announce(p, "AWAS RESET! " + n + " detik", SoundEvents.ANVIL_LAND);
                return;
            }
            case "save" -> {
                if (resetIn == 0) return;
                resetIn = 0;
                announce(p, "RESET BATAL", SoundEvents.PLAYER_LEVELUP);
                return;
            }
            case "shield" -> shield = seconds(n) * 20L;
            case "break" -> shield = 0;
            default -> { return; }
        }
        String title = switch (type) { case "up" -> "LEVEL UP " + level; case "down" -> "LEVEL DOWN " + level; default -> job[2] + ": " + type; };
        announce(p, title, type.equals("break") ? SoundEvents.ANVIL_LAND : SoundEvents.PLAYER_LEVELUP);
    }

    private static int seconds(int n) { return n == 1 ? 10 : n; }

    private void push(ServerPlayer p, double x, double y, double z) {
        p.setDeltaMovement(x, y, z);
        p.connection.send(new ClientboundSetEntityMotionPacket(p));
    }

    private void goTo(ServerPlayer p, int n) {
        Vec3 v = checkpoint(n);
        if (v == null) return;
        push(p, 0, 0, 0);
        p.teleportTo(v.x, v.y, v.z);
        p.resetFallDistance();
    }

    private void announce(ServerPlayer p, String text, SoundEvent sound) {
        // Kalau notif gift masih tampil, efeknya ditulis di bawah nama gift
        if (now < notifUntil) showTitle(p, "\u00a7e" + notifUser, notifGift + "  >  " + text);
        else showTitle(p, text, "");
        p.level().playSound(null, p.blockPosition(), sound, SoundSource.PLAYERS, 1f, 1f);
    }

    private void showTitle(ServerPlayer p, String title, String subtitle) {
        showTitle(p, title, subtitle, 10, 70, 20);
    }

    private void showTitle(ServerPlayer p, String title, String subtitle, int muncul, int tahan, int hilang) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(muncul, tahan, hilang));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }

    private void finish(ServerPlayer p) {
        running = false;
        long best = Long.parseLong(data.getProperty("best", "0"));
        if (best == 0 || ticks < best) { data.setProperty("best", "" + ticks); save(); best = ticks; }
        p.sendSystemMessage(Component.literal("Finish " + time(ticks) + " | Rekor " + time(best)));
    }

    private static String time(long t) { return String.format("%d:%02d.%d", t / 1200, t / 20 % 60, t % 20 / 2); }

    private boolean reached(ServerPlayer p, int n) {
        String s = data.getProperty("zone" + n);
        if (s == null) {
            Vec3 v = checkpoint(n);
            return v != null && p.position().distanceTo(v) < 1.5;
        }
        String[] a = s.split(",");
        return p.getX() >= Double.parseDouble(a[0]) && p.getZ() >= Double.parseDouble(a[1])
            && p.getX() < Double.parseDouble(a[2]) && p.getZ() < Double.parseDouble(a[3]);
    }

    private Vec3 checkpoint(int n) {
        String s = data.getProperty("cp" + n);
        if (s == null) return null;
        String[] a = s.split(",");
        return new Vec3(Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2]));
    }

    private void save() {
        try (var out = Files.newOutputStream(file)) { data.store(out, "Gift Parkour"); } catch (IOException e) { e.printStackTrace(); }
    }
}
