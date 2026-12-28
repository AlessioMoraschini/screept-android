package screept.crypter.engine;

import java.util.Arrays;

/** The private key without its password, for who seals it in another way: here a key of the Android Keystore. Never written in clear. */
public final class OpenIdentity {

	private OpenIdentity() {
	}

	public static byte[] bytes(Identity identity) {
		return identity.privateKey().clone();
	}

	/** Null when these are not the bytes of a private key */
	public static Identity of(byte[] bytes) {
		return bytes.length == Recipients.HYBRID_PRIVATE_BYTES || bytes.length == X25519.KEY_BYTES ? new Identity(Arrays.copyOf(bytes, bytes.length)) : null;
	}
}
