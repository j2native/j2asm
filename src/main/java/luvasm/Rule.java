package luvasm;

interface Rule {
	/** The buffer holds as many elements as parameter lenParam says, or count when lenParam is -1. */
	record Has(Region region, int lenParam, long count) implements Pre {}
	record AtLeast(int param, long k) implements Pre {}
}
