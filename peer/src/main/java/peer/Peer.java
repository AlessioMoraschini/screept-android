package peer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

import screept.crypter.engine.Identity;
import screept.crypter.link.LinkContact;
import screept.crypter.link.LinkGroups;
import screept.crypter.link.LinkRelay;
import screept.crypter.link.LinkSessionManager;

/**
 * A "ScreepT on a PC" without windows, for tests: same engine, own folder and port, driven over HTTP on the loopback.
 * It accepts everybody, so it must never be used for a real chat.
 *
 * <pre>gradlew :peer:run --args="folder chatPort controlPort [relayPort]"</pre>
 */
public final class Peer implements LinkSessionManager.Events {

	private static final String NAME = System.getProperty("peer.name", "PC Peer");

	private final List<String> log = new CopyOnWriteArrayList<String>();
	private final List<LinkGroups.JoinOffer> offers = new CopyOnWriteArrayList<LinkGroups.JoinOffer>();
	private volatile boolean viaServer;
	private LinkSessionManager manager;

	public static void main(String[] args) throws Exception {
		new Peer().run(new File(args[0]), Integer.parseInt(args[1]), Integer.parseInt(args[2]), args.length > 3 ? Integer.parseInt(args[3]) : 0);
	}

	private void run(File dir, int port, int control, int relayPort) throws Exception {
		dir.mkdirs();
		File key = new File(dir, "peer.key");
		char[] password = "test only".toCharArray();
		if (!key.isFile()) {
			Identity.generate().save(key, password);
		}
		if (relayPort > 0) {
			new LinkRelay("0.0.0.0", relayPort).start();
		}
		manager = new LinkSessionManager(Identity.load(key, password), new File(dir, "link_chat.state"), System.getProperty("peer.bind"), port, this);
		manager.setProfile(NAME, null);
		HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", control), 0);
		http.setExecutor(Executors.newCachedThreadPool());
		http.createContext("/", exchange -> {
			String answer;
			int status = 200;
			try {
				answer = command(exchange.getRequestURI().getPath().substring(1), query(exchange.getRequestURI().getRawQuery()),
						new String(read(exchange.getRequestBody()), StandardCharsets.UTF_8));
			} catch (Exception e) {
				status = 500;
				answer = e.toString();
			}
			byte[] bytes = (answer + "\n").getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		http.start();
		System.out.println("peer ready, chat port " + manager.listenPort() + ", control " + control);
	}

	private String command(String what, Map<String, String> q, String body) throws Exception {
		List<String> hints = q.containsKey("hint") ? Arrays.asList(q.get("hint").split(",")) : Arrays.<String>asList();
		LinkContact c = manager.contacts().isEmpty() ? null : manager.contacts().get(0);
		String group = manager.groups().ids().isEmpty() ? null : manager.groups().ids().get(0);
		switch (what) {
		case "log":
			return String.join("\n", log);
		case "state":
			StringBuilder sb = new StringBuilder();
			for (LinkContact x : manager.contacts()) {
				sb.append(x.name()).append(' ').append(x.state()).append(x.isHere() ? " here" : " gone").append(" queued=").append(x.queued()).append(" posted=").append(x.postedTexts().size()).append(" server=").append(x.viaServer())
						.append(" addresses=").append(x.addresses()).append(" safety=").append(manager.safetyNumber(x)).append('\n');
			}
			return sb + "server: " + manager.serverStatus();
		case "invite":
			return manager.createInvite(q.containsKey("relay"), hints, q.containsKey("minutes") ? Integer.parseInt(q.get("minutes")) : 60, q.containsKey("server")).toText();
		case "join":
			return manager.acceptInvite(body, q.containsKey("server")).name();
		case "send":
			return "sent now: " + manager.send(c, body);
		case "delete":
			return "asked: " + manager.sendDelete(c, body);
		case "typing":
			manager.sendTyping(c, true);
			return "ok";
		case "file":
			byte[] data = q.containsKey("path") ? java.nio.file.Files.readAllBytes(new File(q.get("path")).toPath()) : new byte[Integer.parseInt(q.get("size"))];
			manager.sendFile(c, q.get("name"), data, null);
			return "sent " + data.length;
		case "leave": // as the window of the desktop does: it waits for the contact, and calls it
			final LinkContact to = c;
			final byte[] waiting = new byte[Integer.parseInt(q.get("size"))];
			final String as = q.get("name");
			new Thread(() -> leave(to, as, waiting), "leave").start();
			return "waiting";
		case "relay":
			manager.saveSettings(manager.savedPort(), q.get("address"), "", false);
			return "ok";
		case "server":
			manager.saveServerSettings(q.get("url"), q.containsKey("code") ? q.get("code") : "", "", true);
			viaServer = true;
			for (LinkContact x : manager.contacts()) {
				manager.setViaServer(x, true);
			}
			return manager.serverCheck();
		case "wrong-address": // the contact is known, but no longer where it was
			manager.setAddresses(c, Arrays.asList("127.0.0.1:1"), "");
			return "ok";
		case "disconnect":
			manager.disconnect(c);
			return "ok";
		case "group-create":
			return manager.groups().create(q.get("name"), NAME);
		case "group-invite":
			return manager.groups().invite(group, false, hints, 60).toText();
		case "group-join":
			return manager.groups().join(body, NAME, true).safetyCode;
		case "group-accept":
			manager.groups().acceptJoin(offers.remove(0));
			return "ok";
		case "group-send":
			manager.groups().send(group, body);
			return "ok";
		case "group-log":
			StringBuilder lines = new StringBuilder();
			manager.groups().with(group, n -> {
				n.messages().forEach(l -> lines.append(l.author).append(": ").append(l.text).append('\n'));
				return null;
			});
			return lines.toString();
		case "quit":
			manager.close();
			Executors.newSingleThreadScheduledExecutor().schedule(() -> System.exit(0), 300, java.util.concurrent.TimeUnit.MILLISECONDS);
			return "bye";
		default:
			throw new IOException("Unknown command " + what);
		}
	}

	private void leave(LinkContact c, String name, byte[] data) {
		try {
			manager.callIn(c, true);
			for (int tries = 0; tries < 3;) {
				Thread.sleep(3000);
				manager.callIn(c, false);
				if (!c.isHere()) {
					continue;
				}
				try {
					manager.sendFile(c, name, data, null);
					say("LEFT " + name);
					return;
				} catch (IOException e) {
					boolean away = "offline".equals(e.getMessage()) || screept.crypter.link.LinkFiles.ERR_OFFLINE.equals(e.getMessage());
					tries += away ? 0 : 1;
					say("NOT LEFT " + name + " " + e.getMessage());
					Thread.sleep(away ? 120000 : 15000);
				}
			}
			say("GAVE UP " + name);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static Map<String, String> query(String raw) throws IOException {
		Map<String, String> out = new HashMap<String, String>();
		for (String part : raw == null ? new String[0] : raw.split("&")) {
			int eq = part.indexOf('=');
			out.put(eq < 0 ? part : part.substring(0, eq), eq < 0 ? "" : URLDecoder.decode(part.substring(eq + 1), "UTF-8"));
		}
		return out;
	}

	private static byte[] read(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		for (int n = in.read(buffer); n > 0; n = in.read(buffer)) {
			out.write(buffer, 0, n);
		}
		return out.toByteArray();
	}

	private void say(String line) {
		log.add(line);
		System.out.println(line);
	}

	@Override
	public void contactRequest(LinkSessionManager.ContactRequest request) {
		say("REQUEST " + request.safetyNumber());
		request.accept("Phone", viaServer);
	}

	@Override
	public void stateChanged(LinkContact contact) {
		say("STATE " + contact.name() + " " + contact.state());
	}

	@Override
	public void messageReceived(LinkContact contact, String text, long timeMillis) {
		say("TEXT " + text);
	}

	@Override
	public void messageDeleted(LinkContact contact, byte[] tag) {
		say("DELETED");
	}

	@Override
	public void typing(LinkContact contact, boolean typing) {
		say("TYPING " + typing);
	}

	@Override
	public void fileFinished(LinkContact contact, int id, boolean incoming, String name, byte[] data, String error, long timeMillis) {
		say("FILE " + name + " " + (data == null ? error : data.length + " bytes"));
	}

	@Override
	public void groupJoinOffer(LinkGroups.JoinOffer offer) {
		offers.add(offer);
		say("OFFER " + offer.request.name());
	}

	@Override
	public void notice(LinkContact contact, String code) {
		say("NOTICE " + code);
	}

	@Override
	public void problem(String message) {
		say("PROBLEM " + message);
	}
}
