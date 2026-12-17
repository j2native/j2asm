package luvasm;

/** A pointer to read and write through. */
public final class Rw<E> implements Ptr<E> {
	final R64 reg;
	final Region region;
	Rw(R64 reg, Region region) { this.reg = reg; this.region = region; }
	@Override public R64 reg() { return reg; }
	@Override public Region region() { return region; }
	@Override public Rw<E> in(R64 r) { return new Rw<>(r, region); }
}
