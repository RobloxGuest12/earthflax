package com.earthflax.common.identity;

import java.util.Arrays;
import java.util.List;

/**
 * Classic blocky avatar configuration.
 *
 * <p>Colors are 6-digit hex strings without the leading '#'. Besides the body
 * part colors the avatar selects a face texture, a shirt and pants style and
 * simple accessories. All string values are validated against fixed lists so
 * that an avatar received over the network can never inject arbitrary data.
 */
public final class AvatarConfig {

	public static final String DEFAULT_HEAD = "F6C59D";
	public static final String DEFAULT_TORSO = "2B5CFF";
	public static final String DEFAULT_ARM = "F6C59D";
	public static final String DEFAULT_LEG = "2F4F8F";

	public static final List<String> FACES = List.of("smile", "classic", "cool", "wink", "worried", "shades");
	public static final List<String> SHIRTS = List.of("plain", "stripe", "jacket");
	public static final List<String> PANTS = List.of("plain", "jeans", "shorts");
	public static final List<String> HATS = List.of("none", "cap", "beanie", "crown", "tophat");
	public static final List<String> ACCESSORIES = List.of("none", "backpack", "scarf");

	private String head = DEFAULT_HEAD;
	private String torso = DEFAULT_TORSO;
	private String arms = DEFAULT_ARM;
	private String legs = DEFAULT_LEG;
	private String face = "smile";
	private String shirt = "plain";
	private String pants = "plain";
	private String hat = "none";
	private String accessory = "none";

	public AvatarConfig() {
	}

	private AvatarConfig(AvatarConfig other) {
		this.head = other.head();
		this.torso = other.torso();
		this.arms = other.arms();
		this.legs = other.legs();
		this.face = other.face();
		this.shirt = other.shirt();
		this.pants = other.pants();
		this.hat = other.hat();
		this.accessory = other.accessory();
	}

	public String head() {
		return head == null ? DEFAULT_HEAD : head;
	}

	public String torso() {
		return torso == null ? DEFAULT_TORSO : torso;
	}

	public String arms() {
		return arms == null ? DEFAULT_ARM : arms;
	}

	public String legs() {
		return legs == null ? DEFAULT_LEG : legs;
	}

	public String face() {
		return face == null ? "smile" : face;
	}

	public String shirt() {
		return shirt == null ? "plain" : shirt;
	}

	public String pants() {
		return pants == null ? "plain" : pants;
	}

	public String hat() {
		return hat == null ? "none" : hat;
	}

	public String accessory() {
		return accessory == null ? "none" : accessory;
	}

	public void setHead(String head) {
		this.head = normalize(head);
	}

	public void setTorso(String torso) {
		this.torso = normalize(torso);
	}

	public void setArms(String arms) {
		this.arms = normalize(arms);
	}

	public void setLegs(String legs) {
		this.legs = normalize(legs);
	}

	public void setFace(String face) {
		this.face = pick(face, FACES, "smile");
	}

	public void setShirt(String shirt) {
		this.shirt = pick(shirt, SHIRTS, "plain");
	}

	public void setPants(String pants) {
		this.pants = pick(pants, PANTS, "plain");
	}

	public void setHat(String hat) {
		this.hat = pick(hat, HATS, "none");
	}

	public void setAccessory(String accessory) {
		this.accessory = pick(accessory, ACCESSORIES, "none");
	}

	/** @throws IllegalArgumentException if the color is not a 6-digit hex value. */
	public static String normalize(String hex) {
		String value = hex == null ? "" : hex.trim();
		if (value.startsWith("#")) {
			value = value.substring(1);
		}
		if (!value.matches("[0-9A-Fa-f]{6}")) {
			throw new IllegalArgumentException("invalid color '" + hex + "' (expected #RRGGBB)");
		}
		return value.toUpperCase();
	}

	/** Returns a safe copy: invalid colors fall back to defaults, unknown styles to 'none'. */
	public AvatarConfig sanitized() {
		AvatarConfig copy = new AvatarConfig();
		copy.head = safeColor(head, DEFAULT_HEAD);
		copy.torso = safeColor(torso, DEFAULT_TORSO);
		copy.arms = safeColor(arms, DEFAULT_ARM);
		copy.legs = safeColor(legs, DEFAULT_LEG);
		copy.face = pick(face, FACES, "smile");
		copy.shirt = pick(shirt, SHIRTS, "plain");
		copy.pants = pick(pants, PANTS, "plain");
		copy.hat = pick(hat, HATS, "none");
		copy.accessory = pick(accessory, ACCESSORIES, "none");
		return copy;
	}

	public AvatarConfig copy() {
		return new AvatarConfig(this);
	}

	public static int hexToRgb(String hex) {
		String value = normalize(hex);
		return Integer.parseInt(value, 16);
	}

	public static String rgbToHex(int rgb) {
		return String.format("%06X", rgb & 0xFFFFFF);
	}

	/** Converts a 0xRRGGBB integer into float RGBA components. */
	public static float[] rgbToFloats(int rgb) {
		return new float[] {
			((rgb >> 16) & 0xFF) / 255f,
			((rgb >> 8) & 0xFF) / 255f,
			(rgb & 0xFF) / 255f,
			1f
		};
	}

	private static String safeColor(String value, String fallback) {
		try {
			return normalize(value);
		} catch (IllegalArgumentException e) {
			return fallback;
		}
	}

	private static String pick(String value, List<String> allowed, String fallback) {
		if (value == null) {
			return fallback;
		}
		String v = value.trim().toLowerCase();
		return allowed.contains(v) ? v : fallback;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof AvatarConfig other)) {
			return false;
		}
		return head().equals(other.head()) && torso().equals(other.torso()) && arms().equals(other.arms())
			&& legs().equals(other.legs()) && face().equals(other.face()) && shirt().equals(other.shirt())
			&& pants().equals(other.pants()) && hat().equals(other.hat())
			&& accessory().equals(other.accessory());
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(new String[] {head(), torso(), arms(), legs(), face(), shirt(), pants(), hat(), accessory()});
	}

	@Override
	public String toString() {
		return "Avatar[head=#" + head() + " torso=#" + torso() + " arms=#" + arms() + " legs=#" + legs()
			+ " face=" + face() + " shirt=" + shirt() + " pants=" + pants() + " hat=" + hat()
			+ " accessory=" + accessory() + "]";
	}
}
