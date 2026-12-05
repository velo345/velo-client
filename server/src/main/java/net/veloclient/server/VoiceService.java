package net.veloclient.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Velo party voice: who is connected, what they're allowed to hear, and the encrypted UDP routing between them
 * ({@link VoiceRelay} owns the socket and hands every datagram to {@link #onPacket}).
 *
 * <p>Each member's game (or launcher) joins over HTTPS ({@code /v1/voice/join}, an X25519 exchange - see
 * {@link VoiceCrypto}) and gets a session: its own id and keys. The relay decrypts a member's Opus frame and
 * re-encrypts it for every other member of the same party who may hear it: not blocked either way (friends block
 * list), not voice-muted by the listener, not deafened. Launcher sessions only receive when the same player has no
 * game connected, so nobody hears the party twice.
 *
 * <p>Reports: every party's last {@value #RING_MILLIS} ms of Opus frames sit in a RAM-only ring buffer so a member can
 * attach the last minute to a report. Nothing here is ever written to disk except per-player voice mutes.
 */
final class VoiceService {

	static final String GAME = "game";
	static final String LAUNCHER = "launcher";
	static final int MAX_OPUS = 1000;
	static final int MAX_DATAGRAM = VoiceCrypto.OVERHEAD + 32 + MAX_OPUS;
	static final long RING_MILLIS = 60_000;
	static final long SESSION_TIMEOUT_MILLIS = 20_000;
	static final long UNCONFIRMED_TIMEOUT_MILLIS = 30_000;
	static final long KEEPALIVE_MILLIS = 2_000;
	static final long SPEAKING_MILLIS = 300;
	private static final int MAX_SESSIONS = 6000;
	private static final long RING_MAX_BYTES = 6L * 1024 * 1024;
	private static final long ROUTE_MILLIS = 1_000;
	private static final long BROADCAST_GAP_MILLIS = 400;
	/** Packets per second a session may send (50 audio + keepalives), with a burst for jitter. */
	private static final double RATE = 70;
	private static final double BURST = 140;
	private static final RateLimiter.Window[] JOIN_LIMIT = {new RateLimiter.Window(12, 60_000), new RateLimiter.Window(60, 3_600_000)};
	private static final RateLimiter.Window[] MUTE_LIMIT = {new RateLimiter.Window(30, 60_000)};
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Sends one datagram (the relay's socket; tests capture). */
	interface Out {
		void send(InetSocketAddress to, byte[] data);
	}

	/** What a member's client reports about itself in keepalives. */
	static final int F_MUTED = 1;
	static final int F_DEAFENED = 2;
	static final int F_NO_MIC = 4;
	static final int F_MODE_3D = 8;

	/** One member's voice as the party sees it (party JSON {@code members[].voiceState}, launcher poll). */
	record StateView(boolean connected, boolean muted, boolean deafened, boolean noMic, String mode, String kind, boolean speaking) {
	}

	record JoinResult(String session, String key, String host, int port, long keepalive, long timeout, String mode) {
	}

	record PartyVoiceView(List<String> speaking, Map<String, StateView> states) {
	}

	/** One frame in a party's report ring. */
	record Frame(long at, String speaker, int seq, byte[] opus) {
	}

	static final class Session {
		final long id;
		final String uuid;
		final String kind;
		final VoiceCrypto.Opener opener;
		final VoiceCrypto.Sealer sealer;
		final long created = System.currentTimeMillis();
		volatile InetSocketAddress address;
		volatile long lastSeen;
		volatile long lastAudio;
		volatile boolean ended = true;
		volatile int flags;
		private double tokens = BURST;
		private long tokensAt = System.nanoTime();

		Session(long id, String uuid, String kind, VoiceCrypto.Opener opener, VoiceCrypto.Sealer sealer, int flags) {
			this.id = id;
			this.uuid = uuid;
			this.kind = kind;
			this.opener = opener;
			this.sealer = sealer;
			this.flags = flags;
		}

		synchronized boolean take() {
			long now = System.nanoTime();
			tokens = Math.min(BURST, tokens + (now - tokensAt) / 1e9 * RATE);
			tokensAt = now;
			if (tokens < 1) {
				return false;
			}
			tokens -= 1;
			return true;
		}

		boolean speaking(long now) {
			return !ended && now - lastAudio < SPEAKING_MILLIS;
		}
	}

	/** Who a speaker's audio may reach right now (refreshed once a second). */
	private record Route(long at, String partyId, List<String> listeners) {
	}

	private static final class Ring {
		final ArrayDeque<Frame> frames = new ArrayDeque<>();
		long bytes;
	}

	private static final class Data {
		/** listener uuid -> speakers they never want to hear */
		Map<String, Set<String>> mutes = new LinkedHashMap<>();
	}

	private final SocialService social;
	private final PartyService parties;
	private final StaffService staff;
	private final Path file;
	private final String host;
	private final int port;
	private final SecureRandom random = new SecureRandom();
	private final Map<Long, Session> sessions = new ConcurrentHashMap<>();
	/** uuid -> kind -> session */
	private final Map<String, Map<String, Session>> byUuid = new ConcurrentHashMap<>();
	private final Map<String, Route> routes = new ConcurrentHashMap<>();
	private final Map<String, Ring> rings = new ConcurrentHashMap<>();
	private final Set<String> dirty = ConcurrentHashMap.newKeySet();
	private final Map<String, Long> lastBroadcast = new ConcurrentHashMap<>();
	private volatile Out out = (to, data) -> {
	};
	private Data data = new Data();
	private final VoiceClips clips;
	private int banChecks;

	VoiceService(SocialService social, PartyService parties, StaffService staff, Path dataDir, String host, int port) {
		this.social = social;
		this.parties = parties;
		this.staff = staff;
		this.file = dataDir == null ? null : dataDir.resolve("voice.json");
		this.host = host;
		this.port = port;
		this.clips = new VoiceClips(dataDir);
		load();
		parties.voiceStates = this::stateOf;
	}

	void setOut(Out out) {
		this.out = out;
	}

	// ---- joining ----

	JoinResult join(String uuid, String kind, String clientKey, int flags) throws SocialService.SocialException {
		social.rateLimit(uuid, "voice-join", JOIN_LIMIT);
		if (staff != null) {
			staff.check(uuid, "voice");
		}
		String k = LAUNCHER.equals(kind) ? LAUNCHER : GAME;
		if (sessions.size() >= MAX_SESSIONS) {
			throw new SocialService.SocialException(503, "Voice is full right now - try again soon");
		}
		try {
			byte[] raw = Base64.getDecoder().decode(clientKey == null ? "" : clientKey);
			KeyPair mine = VoiceCrypto.newKeyPair();
			byte[] shared = VoiceCrypto.sharedSecret(mine.getPrivate(), VoiceCrypto.publicFromRaw(raw));
			long id;
			do {
				id = random.nextLong();
			} while (id == 0 || sessions.containsKey(id));
			byte[][] keys = VoiceCrypto.sessionKeys(shared, id);
			Session session = new Session(id, uuid, k, new VoiceCrypto.Opener(keys[0], VoiceCrypto.SALT_C2S),
					new VoiceCrypto.Sealer(keys[1], VoiceCrypto.SALT_S2C, id), flags & 0xFF);
			Session old = byUuid.computeIfAbsent(uuid, x -> new ConcurrentHashMap<>()).put(k, session);
			if (old != null) {
				sessions.remove(old.id);
			}
			sessions.put(id, session);
			markDirty(uuid);
			return new JoinResult(String.format("%016x", id), Base64.getEncoder().encodeToString(VoiceCrypto.rawPublic(mine.getPublic())),
					host, port, KEEPALIVE_MILLIS, SESSION_TIMEOUT_MILLIS, (flags & F_MODE_3D) != 0 ? "3d" : "2d");
		} catch (IllegalArgumentException | GeneralSecurityException e) {
			throw new SocialService.SocialException(400, "Bad voice key");
		}
	}

	void leave(String uuid, String kind) {
		Map<String, Session> mine = byUuid.get(uuid);
		if (mine == null) {
			return;
		}
		Session session = kind == null ? null : mine.remove(kind);
		if (kind == null) {
			for (Session s : mine.values()) {
				sessions.remove(s.id);
			}
			mine.clear();
		} else if (session != null) {
			sessions.remove(session.id);
		}
		if (mine.isEmpty()) {
			byUuid.remove(uuid);
		}
		markDirty(uuid);
	}

	/** Ends every session of {@code uuid} with a reason their client shows (voice ban). */
	void kick(String uuid, String reason) {
		Map<String, Session> mine = byUuid.remove(uuid);
		if (mine == null) {
			return;
		}
		byte[] text = (reason == null ? "" : reason).getBytes(StandardCharsets.UTF_8);
		for (Session s : mine.values()) {
			sessions.remove(s.id);
			if (s.address != null) {
				out.send(s.address, s.sealer.seal(VoiceCrypto.S_KICK, text, 0, Math.min(text.length, 300)));
			}
		}
		markDirty(uuid);
	}

	// ---- packets ----

	void onPacket(byte[] packet, int length, InetSocketAddress from) {
		if (length > MAX_DATAGRAM) {
			return;
		}
		long id = VoiceCrypto.sessionOf(packet, length);
		Session session = id == 0 ? null : sessions.get(id);
		// Unknown or forged packets get no answer at all: the relay can't be used to reflect traffic.
		if (session == null || !session.take()) {
			return;
		}
		byte[] plain = session.opener.open(packet, length);
		if (plain == null) {
			return;
		}
		long now = System.currentTimeMillis();
		session.address = from;
		session.lastSeen = now;
		switch (packet[2]) {
			case VoiceCrypto.PING -> {
				if (plain.length >= 1) {
					int flags = plain[0] & 0xFF;
					if (flags != session.flags) {
						session.flags = flags;
						markDirty(session.uuid);
					}
				}
				byte[] pong = new byte[17];
				VoiceCrypto.putLong(pong, 0, VoiceCrypto.getLong(packet, 12));
				VoiceCrypto.putLong(pong, 8, now);
				pong[16] = (byte) Math.min(255, connectedMates(session.uuid));
				out.send(from, session.sealer.seal(VoiceCrypto.S_PONG, pong, 0, pong.length));
			}
			case VoiceCrypto.AUDIO -> audio(session, plain, now);
			case VoiceCrypto.BYE -> leave(session.uuid, session.kind);
			default -> {
			}
		}
	}

	private void audio(Session session, byte[] plain, long now) {
		if (plain.length < 5 || plain.length - 5 > MAX_OPUS || (session.flags & F_MUTED) != 0 || superseded(session)) {
			return;
		}
		int seq = VoiceCrypto.getInt(plain, 0);
		boolean end = (plain[4] & 1) != 0;
		session.lastAudio = now;
		session.ended = end;
		Route route = route(session.uuid, now);
		if (route.partyId == null) {
			return;
		}
		byte[] opus = java.util.Arrays.copyOfRange(plain, 5, plain.length);
		if (opus.length > 0) {
			remember(route.partyId, new Frame(now, session.uuid, seq, opus));
		}
		byte[] forward = new byte[16 + 5 + opus.length];
		putUuid(forward, 0, session.uuid);
		VoiceCrypto.putInt(forward, 16, seq);
		forward[20] = (byte) ((end ? 1 : 0) | (LAUNCHER.equals(session.kind) ? 2 : 0));
		System.arraycopy(opus, 0, forward, 21, opus.length);
		for (String listener : route.listeners) {
			Session target = receiver(listener);
			if (target != null && target.address != null && (target.flags & F_DEAFENED) == 0) {
				out.send(target.address, target.sealer.seal(VoiceCrypto.S_AUDIO, forward, 0, forward.length));
			}
		}
	}

	/** A launcher doesn't talk while the same player's game is in voice. */
	private boolean superseded(Session session) {
		if (!LAUNCHER.equals(session.kind)) {
			return false;
		}
		Map<String, Session> mine = byUuid.get(session.uuid);
		Session game = mine == null ? null : mine.get(GAME);
		return game != null && game.address != null;
	}

	/** The session that plays a listener's audio: their game if it's connected, else their launcher. */
	private Session receiver(String uuid) {
		Map<String, Session> mine = byUuid.get(uuid);
		if (mine == null) {
			return null;
		}
		Session game = mine.get(GAME);
		if (game != null && game.address != null) {
			return game;
		}
		return mine.get(LAUNCHER);
	}

	private Route route(String speaker, long now) {
		Route route = routes.get(speaker);
		if (route != null && now - route.at < ROUTE_MILLIS) {
			return route;
		}
		String partyId = parties.partyIdOf(speaker);
		List<String> listeners = new ArrayList<>();
		if (partyId != null) {
			for (String mate : parties.partyMates(speaker)) {
				if (!social.blockedEitherWay(speaker, mate) && !mutes(mate).contains(speaker)) {
					listeners.add(mate);
				}
			}
		}
		route = new Route(now, partyId, List.copyOf(listeners));
		routes.put(speaker, route);
		return route;
	}

	private int connectedMates(String uuid) {
		int count = 0;
		for (String mate : parties.partyMates(uuid)) {
			if (receiver(mate) != null) {
				count++;
			}
		}
		return count;
	}

	// ---- the report ring (RAM only) ----

	private void remember(String partyId, Frame frame) {
		Ring ring = rings.computeIfAbsent(partyId, x -> new Ring());
		synchronized (ring) {
			ring.frames.addLast(frame);
			ring.bytes += frame.opus().length + 48;
			trim(ring, frame.at());
		}
	}

	private static void trim(Ring ring, long now) {
		while (!ring.frames.isEmpty() && (now - ring.frames.peekFirst().at() > RING_MILLIS || ring.bytes > RING_MAX_BYTES)) {
			ring.bytes -= ring.frames.removeFirst().opus().length + 48;
		}
	}

	/**
	 * The last minute of {@code reporter}'s party voice for a report: only speakers the reporter could hear (not blocked
	 * or muted by them), copied out of the ring. Empty without a party.
	 */
	List<Frame> lastMinute(String reporter) {
		String partyId = parties.partyIdOf(reporter);
		Ring ring = partyId == null ? null : rings.get(partyId);
		if (ring == null) {
			return List.of();
		}
		Set<String> muted = mutes(reporter);
		List<Frame> out = new ArrayList<>();
		long now = System.currentTimeMillis();
		synchronized (ring) {
			trim(ring, now);
			for (Frame f : ring.frames) {
				if (!muted.contains(f.speaker()) && (f.speaker().equals(reporter) || !social.blockedEitherWay(reporter, f.speaker()))) {
					out.add(f);
				}
			}
		}
		return out;
	}

	// ---- state ----

	StateView stateOf(String uuid) {
		Map<String, Session> mine = byUuid.get(uuid);
		if (mine == null || mine.isEmpty()) {
			return null;
		}
		Session s = mine.get(GAME);
		if (s == null || s.address == null) {
			Session launcher = mine.get(LAUNCHER);
			s = launcher != null ? launcher : s;
		}
		long now = System.currentTimeMillis();
		int f = s.flags;
		return new StateView(s.address != null, (f & F_MUTED) != 0, (f & F_DEAFENED) != 0, (f & F_NO_MIC) != 0,
				(f & F_MODE_3D) != 0 ? "3d" : "2d", s.kind, s.speaking(now));
	}

	/** Speaking + states of {@code me}'s party (the launcher polls this; games hear it from the audio itself). */
	PartyVoiceView partyView(String me) {
		List<String> members = new ArrayList<>(parties.partyMates(me));
		members.add(me);
		List<String> speaking = new ArrayList<>();
		Map<String, StateView> states = new LinkedHashMap<>();
		for (String uuid : members) {
			StateView state = stateOf(uuid);
			if (state != null) {
				states.put(uuid, state);
				if (state.speaking()) {
					speaking.add(uuid);
				}
			}
		}
		return new PartyVoiceView(speaking, states);
	}

	// ---- per-player mutes ----

	synchronized Set<String> mutes(String uuid) {
		Set<String> set = data.mutes.get(uuid);
		return set == null ? Set.of() : Set.copyOf(set);
	}

	void setMuted(String me, String target, boolean muted) throws SocialService.SocialException {
		social.rateLimit(me, "voice-mute", MUTE_LIMIT);
		if (me.equals(target)) {
			throw new SocialService.SocialException(400, "That's you");
		}
		synchronized (this) {
			Set<String> set = data.mutes.computeIfAbsent(me, x -> new HashSet<>());
			if (muted) {
				if (set.size() >= 1000) {
					throw new SocialService.SocialException(400, "Too many muted players");
				}
				set.add(target);
			} else {
				set.remove(target);
				if (set.isEmpty()) {
					data.mutes.remove(me);
				}
			}
			save();
		}
		routes.clear();
	}

	/** Forget cached routes (a block, ban or party change should apply right away). */
	void invalidate() {
		routes.clear();
	}

	// ---- housekeeping (every ~100 ms from the relay's ticker) ----

	void tick() {
		long now = System.currentTimeMillis();
		for (Session s : sessions.values()) {
			boolean stale = s.lastSeen == 0 ? now - s.created > UNCONFIRMED_TIMEOUT_MILLIS : now - s.lastSeen > SESSION_TIMEOUT_MILLIS;
			if (stale) {
				leave(s.uuid, s.kind);
			}
		}
		if (!dirty.isEmpty()) {
			for (String uuid : List.copyOf(dirty)) {
				long last = lastBroadcast.getOrDefault(uuid, 0L);
				if (now - last >= BROADCAST_GAP_MILLIS) {
					dirty.remove(uuid);
					lastBroadcast.put(uuid, now);
					routes.remove(uuid);
					parties.refresh(uuid);
				}
			}
		}
		lastBroadcast.entrySet().removeIf(e -> now - e.getValue() > 60_000 && !dirty.contains(e.getKey()));
		rings.entrySet().removeIf(e -> {
			synchronized (e.getValue()) {
				trim(e.getValue(), now);
				return e.getValue().frames.isEmpty();
			}
		});
	}

	VoiceClips clips() {
		return clips;
	}

	/** Once a second: voice bans take effect on live sessions too (and hourly: expired report clips go). */
	void checkBans() {
		if (++banChecks % 3600 == 1) {
			clips.sweep();
		}
		if (staff == null) {
			return;
		}
		for (String uuid : List.copyOf(byUuid.keySet())) {
			StaffService.Ban ban = staff.banFor(uuid, "voice");
			if (ban != null) {
				kick(uuid, "You're banned from voice chat: " + ban.reason);
			}
		}
	}

	int sessionCount() {
		return sessions.size();
	}

	private void markDirty(String uuid) {
		dirty.add(uuid);
	}

	// ---- helpers ----

	static void putUuid(byte[] b, int at, String uuid) {
		for (int i = 0; i < 16; i++) {
			b[at + i] = (byte) Integer.parseInt(uuid, i * 2, i * 2 + 2, 16);
		}
	}

	static String getUuid(byte[] b, int at) {
		StringBuilder sb = new StringBuilder(32);
		for (int i = 0; i < 16; i++) {
			sb.append(Character.forDigit((b[at + i] >> 4) & 0xF, 16)).append(Character.forDigit(b[at + i] & 0xF, 16));
		}
		return sb.toString();
	}

	private synchronized void load() {
		if (file == null || !Files.exists(file)) {
			return;
		}
		try {
			Data loaded = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
			if (loaded != null && loaded.mutes != null) {
				data = loaded;
			}
		} catch (IOException | RuntimeException e) {
			System.out.println("[voice] could not read " + file + ": " + e.getMessage());
		}
	}

	private synchronized void save() {
		if (file == null) {
			return;
		}
		try {
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException e) {
			System.out.println("[voice] could not save " + file + ": " + e.getMessage());
		}
	}

	static Map<String, Object> describe(VoiceService voice) {
		Map<String, Object> out = new HashMap<>();
		out.put("sessions", voice.sessionCount());
		return out;
	}
}
