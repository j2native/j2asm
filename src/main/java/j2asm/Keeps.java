package j2asm;

/** Leaves every flag as it was: moves, loads, stores, lea, all vector code. */
public sealed interface Keeps extends Straight, AfterFlags permits Op.Mov64, Op.MovImm, Op.Store64, Op.Mov32, Op.Store32, Op.Lea, Op.Not, Op.Cpuid, Op.Xgetbv,
	Op.Arith, Op.Scalar, Op.Load, Op.Store, Op.Broadcast, Op.LoadSs, Op.StoreSs, Op.Extract128, Op.Movsxd, Op.BroadcastX, Op.Vzeroupper, Op.LoadDq, Op.StoreDq, Op.BroadcastI, Op.ExtractI128, Op.MovdIn, Op.MovdOut, Op.Pextrd,
	Op.Movzx, Op.Store8, Op.Store16,
	Op.Widen, Op.WidenLoad, Op.Spread, Op.SpreadX, Op.ShiftV, Op.Shufd, Op.Perm128, Op.MovqIn, Op.MovqOut, Op.MovqLoad, Op.MovqStore, Op.MovqCopy {}
