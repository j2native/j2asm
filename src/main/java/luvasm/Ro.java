package luvasm;

/** A pointer to read through. */
public final class Ro<E> implements Ptr<E> {
	final R64 reg;
	final Region region;
	Ro(R64 reg, Region region) { this.reg = reg; this.region = region; }
	@Override public R64 reg() { return reg; }
	@Override public Region region() { return region; }
	@Override public Ro<E> in(R64 r) { return new Ro<>(r, region); }
}
