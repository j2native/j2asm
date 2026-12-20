package j2asm;

import java.lang.classfile.*;
import java.lang.constant.*;
import java.lang.invoke.*;
import static java.lang.constant.ConstantDescs.*;

/**
 * The object a linked function is called through. Each one gets a small class of its own, made at run time, that implements the interface and holds the
 * function's handle as a constant of the class. So the JVM compiles the whole call in place wherever the object is kept, also in an ordinary variable.
 * The idea is JPassport's.
 */
final class Linked {
	/** The handle the class was defined with. */
	static final DynamicConstantDesc<?> HANDLE = DynamicConstantDesc.ofNamed(ofConstantBootstrap(CD_MethodHandles, "classData", CD_Object), DEFAULT_NAME, CD_MethodHandle);

	/** An iface whose one abstract method is called name, has exactly the type of h, and calls h. What h throws comes out as it is. */
	static <I> I of(Class<I> iface, String name, MethodHandle h) throws ReflectiveOperationException {
		var home = home(iface); var type = h.type().describeConstable().orElseThrow();
		var bytes = ClassFile.of().build(ClassDesc.of(home.lookupClass().getPackageName(), "Linked"), c -> c
			.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER).withInterfaceSymbols(iface.describeConstable().orElseThrow())
			.withMethodBody(INIT_NAME, MTD_void, ClassFile.ACC_PUBLIC, b -> b.aload(0).invokespecial(CD_Object, INIT_NAME, MTD_void).return_())
			.withMethodBody(name, type, ClassFile.ACC_PUBLIC, b -> {
				b.ldc(HANDLE); var slot = 1;
				for (var p : type.parameterList()) { var kind = TypeKind.from(p); b.loadLocal(kind, slot); slot += kind.slotSize(); }
				b.invokevirtual(CD_MethodHandle, "invokeExact", type).return_(TypeKind.from(type.returnType()));
			}));
		var made = home.defineHiddenClassWithClassData(bytes, h, true); // it and its constructor are public: the package is that of the interface, which need not be this one
		return iface.cast(made.lookupClass().getDeclaredConstructors()[0].newInstance());
	}
	/** Where the class is defined: beside the interface, which then need not be public; beside this class when the interface is in another module and can be seen from here. */
	static MethodHandles.Lookup home(Class<?> iface) throws ReflectiveOperationException {
		var here = MethodHandles.lookup();
		if (iface.getModule() == Linked.class.getModule()) return MethodHandles.privateLookupIn(iface, here);
		if (here.findClass(iface.getName()) != iface) throw new ClassNotFoundException(iface.getName());
		return here;
	}
}
