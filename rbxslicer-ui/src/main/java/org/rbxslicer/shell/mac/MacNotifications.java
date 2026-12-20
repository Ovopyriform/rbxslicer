package org.rbxslicer.shell.mac;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.browser.NotificationCoordinator;

/**
 * macOS notifications through {@code UNUserNotificationCenter}, reached with the foreign function
 * API, so they are shown under the application's own name and icon.
 *
 * <p>Only works inside an application bundle: {@code UNUserNotificationCenter} raises an Objective-C
 * exception, which would take the JVM down, anywhere else. Under a bare {@code java} (a development
 * run), on other platforms, after any failure to set up, and once macOS has refused authorization,
 * {@link #isAvailable()} is {@code false}.
 */
public final class MacNotifications implements NotificationCoordinator.NativeSink
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** {@code UNAuthorizationOptionSound | UNAuthorizationOptionAlert}. */
	private static final long AUTHORIZATION_OPTIONS = (1 << 1) | (1 << 2);
	/** {@code UNNotificationPresentationOption} sound, list and banner. */
	private static final long PRESENTATION_OPTIONS = (1 << 1) | (1 << 3) | (1 << 4);

	private static final int BLOCK_IS_GLOBAL = 1 << 28;
	private static final long BLOCK_SIZE = 32;
	private static final long BLOCK_INVOKE_OFFSET = 16;

	private final Runnable onActivate;
	private final Linker linker = Linker.nativeLinker();

	private MethodHandle getClass;
	private MethodHandle registerSelector;
	private MethodHandle poolPush;
	private MethodHandle poolPop;
	private MemorySegment msgSend;
	/** {@code null} when notifications cannot be used here. */
	private volatile MemorySegment center;
	private volatile boolean refused;

	/**
	 * Connects to the notification centre and, the first time the application runs, asks the user
	 * for permission.
	 *
	 * @param onActivate run when the user clicks a notification; called on the AppKit main thread
	 */
	public MacNotifications(Runnable onActivate)
	{
		this.onActivate = onActivate;
		if (!System.getProperty("os.name", "").startsWith("Mac"))
			return;
		try
		{
			connect();
		}
		catch (Throwable t)
		{
			LOGGER.warn("Could not set up macOS notifications", t);
			center = null;
		}
	}

	@Override
	public boolean isAvailable()
	{
		return center != null && !refused;
	}

	/** Shows a notification. The {@code tone} has no macOS equivalent and is ignored. */
	@Override
	public void show(String title, String body, String tone)
	{
		MemorySegment target = center;
		if (target == null)
			return;
		try (Arena arena = Arena.ofConfined())
		{
			MemorySegment pool = (MemorySegment) poolPush.invoke();
			try
			{
				MemorySegment content = send(send(cls("UNMutableNotificationContent"), "alloc"), "init");
				send(content, "setTitle:", string(arena, title));
				send(content, "setBody:", string(arena, body));
				send(content, "setSound:", send(cls("UNNotificationSound"), "defaultSound"));
				MemorySegment request = send(cls("UNNotificationRequest"), "requestWithIdentifier:content:trigger:",
						string(arena, UUID.randomUUID().toString()), content, MemorySegment.NULL);
				send(target, "addNotificationRequest:withCompletionHandler:", request, MemorySegment.NULL);
				send(content, "release");
			}
			finally
			{
				poolPop.invoke(pool);
			}
		}
		catch (Throwable t)
		{
			LOGGER.warn("Could not show a macOS notification", t);
		}
	}

	private void connect() throws Throwable
	{
		SymbolLookup objc = library("/usr/lib/libobjc.A.dylib");
		getClass = function(objc, "objc_getClass", FunctionDescriptor.of(ADDRESS, ADDRESS));
		registerSelector = function(objc, "sel_registerName", FunctionDescriptor.of(ADDRESS, ADDRESS));
		poolPush = function(objc, "objc_autoreleasePoolPush", FunctionDescriptor.of(ADDRESS));
		poolPop = function(objc, "objc_autoreleasePoolPop", FunctionDescriptor.ofVoid(ADDRESS));
		msgSend = objc.findOrThrow("objc_msgSend");
		library("/System/Library/Frameworks/Foundation.framework/Foundation");
		library("/System/Library/Frameworks/UserNotifications.framework/UserNotifications");

		MemorySegment pool = (MemorySegment) poolPush.invoke();
		try
		{
			MemorySegment bundle = send(cls("NSBundle"), "mainBundle");
			MemorySegment identifier = send(bundle, "bundleIdentifier");
			String path = javaString(send(bundle, "bundlePath"));
			if (identifier.equals(MemorySegment.NULL) || !path.endsWith(".app"))
			{
				LOGGER.debug("Not running from an application bundle ({}) - no macOS notifications", path);
				return;
			}

			MemorySegment current = send(cls("UNUserNotificationCenter"), "currentNotificationCenter");
			send(current, "setDelegate:", send(send(delegateClass(objc), "alloc"), "init"));
			requestAuthorization(current);
			center = current;
		}
		finally
		{
			poolPop.invoke(pool);
		}
	}

	private void requestAuthorization(MemorySegment target) throws Throwable
	{
		MemorySegment completion = globalBlock(upcall("authorizationAnswered",
				FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, ADDRESS)));
		// The one message here with a non-pointer argument, so it cannot go through send().
		linker.downcallHandle(msgSend, FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, JAVA_LONG, ADDRESS))
				.invoke(target, selector("requestAuthorizationWithOptions:completionHandler:"), AUTHORIZATION_OPTIONS,
						completion);
	}

	/** An Objective-C class implementing {@code UNUserNotificationCenterDelegate}. */
	private MemorySegment delegateClass(SymbolLookup objc) throws Throwable
	{
		MethodHandle allocate = function(objc, "objc_allocateClassPair",
				FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));
		MethodHandle addMethod = function(objc, "class_addMethod",
				FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
		MethodHandle register = function(objc, "objc_registerClassPair", FunctionDescriptor.ofVoid(ADDRESS));

		Arena arena = Arena.global();
		MemorySegment type = (MemorySegment) allocate.invoke(cls("NSObject"),
				arena.allocateFrom("RbxNotificationDelegate"), 0L);
		if (type.equals(MemorySegment.NULL))
			throw new IllegalStateException("The notification delegate class is already registered");

		FunctionDescriptor method = FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS);
		MemorySegment encoding = arena.allocateFrom("v@:@@@?");
		boolean presents = (boolean) addMethod.invoke(type,
				selector("userNotificationCenter:willPresentNotification:withCompletionHandler:"),
				upcall("willPresent", method), encoding);
		boolean responds = (boolean) addMethod.invoke(type,
				selector("userNotificationCenter:didReceiveNotificationResponse:withCompletionHandler:"),
				upcall("didReceive", method), encoding);
		if (!presents || !responds)
			throw new IllegalStateException("Could not add the notification delegate methods");
		register.invoke(type);
		return type;
	}

	// Upcalls: nothing may be thrown out of these, or the JVM exits.

	@SuppressWarnings("unused")
	private void authorizationAnswered(MemorySegment block, boolean granted, MemorySegment error)
	{
		try
		{
			refused = !granted;
			if (granted)
				return;
			String reason = error.equals(MemorySegment.NULL) ? "not allowed by the user"
					: javaString(send(error, "localizedDescription"));
			LOGGER.info("macOS notifications are unavailable: {}", reason);
		}
		catch (Throwable t)
		{
			LOGGER.warn("Could not read the notification authorization answer", t);
		}
	}

	/** Shows the banner even while the application is in front. */
	@SuppressWarnings("unused")
	private void willPresent(MemorySegment self, MemorySegment cmd, MemorySegment notificationCenter,
			MemorySegment notification, MemorySegment handler)
	{
		try
		{
			blockFunction(handler, FunctionDescriptor.ofVoid(ADDRESS, JAVA_LONG))
					.invoke(handler, PRESENTATION_OPTIONS);
		}
		catch (Throwable t)
		{
			LOGGER.warn("Could not present a macOS notification", t);
		}
	}

	@SuppressWarnings("unused")
	private void didReceive(MemorySegment self, MemorySegment cmd, MemorySegment notificationCenter,
			MemorySegment response, MemorySegment handler)
	{
		try
		{
			onActivate.run();
			blockFunction(handler, FunctionDescriptor.ofVoid(ADDRESS)).invoke(handler);
		}
		catch (Throwable t)
		{
			LOGGER.warn("Could not handle a notification click", t);
		}
	}

	// Objective-C runtime plumbing.

	private static SymbolLookup library(String path)
	{
		return SymbolLookup.libraryLookup(path, Arena.global());
	}

	private MethodHandle function(SymbolLookup library, String name, FunctionDescriptor descriptor)
	{
		return linker.downcallHandle(library.findOrThrow(name), descriptor);
	}

	private MemorySegment cls(String name) throws Throwable
	{
		try (Arena arena = Arena.ofConfined())
		{
			MemorySegment type = (MemorySegment) getClass.invoke(arena.allocateFrom(name));
			if (type.equals(MemorySegment.NULL))
				throw new IllegalStateException("No Objective-C class " + name);
			return type;
		}
	}

	private MemorySegment selector(String name) throws Throwable
	{
		try (Arena arena = Arena.ofConfined())
		{
			return (MemorySegment) registerSelector.invoke(arena.allocateFrom(name));
		}
	}

	/**
	 * Sends a message whose arguments are all pointers. For a {@code void} method the result is
	 * meaningless and must be ignored.
	 */
	private MemorySegment send(MemorySegment receiver, String name, MemorySegment... arguments) throws Throwable
	{
		ValueLayout[] layouts = Collections.nCopies(arguments.length + 2, ADDRESS).toArray(ValueLayout[]::new);
		MemorySegment[] all = new MemorySegment[arguments.length + 2];
		all[0] = receiver;
		all[1] = selector(name);
		System.arraycopy(arguments, 0, all, 2, arguments.length);
		return (MemorySegment) linker.downcallHandle(msgSend, FunctionDescriptor.of(ADDRESS, layouts))
				.invokeWithArguments(Arrays.asList(all));
	}

	private MemorySegment string(Arena arena, String value) throws Throwable
	{
		return send(cls("NSString"), "stringWithUTF8String:", arena.allocateFrom(value));
	}

	private String javaString(MemorySegment nsString) throws Throwable
	{
		return send(nsString, "UTF8String").reinterpret(Long.MAX_VALUE).getString(0);
	}

	private MemorySegment upcall(String name, FunctionDescriptor descriptor) throws ReflectiveOperationException
	{
		MethodType type = descriptor.toMethodType();
		MethodHandle handle = MethodHandles.lookup().findVirtual(MacNotifications.class, name, type).bindTo(this);
		return linker.upcallStub(handle, descriptor, Arena.global());
	}

	/** A block that captures nothing, laid out as the Blocks ABI's global block literal. */
	private static MemorySegment globalBlock(MemorySegment invoke)
	{
		Arena arena = Arena.global();
		MemorySegment descriptor = arena.allocate(JAVA_LONG, 2);
		descriptor.setAtIndex(JAVA_LONG, 1, BLOCK_SIZE);
		MemorySegment block = arena.allocate(BLOCK_SIZE, ADDRESS.byteSize());
		block.set(ADDRESS, 0, library("/usr/lib/libSystem.B.dylib").findOrThrow("_NSConcreteGlobalBlock"));
		block.set(JAVA_INT, 8, BLOCK_IS_GLOBAL);
		block.set(ADDRESS, BLOCK_INVOKE_OFFSET, invoke);
		block.set(ADDRESS, BLOCK_INVOKE_OFFSET + ADDRESS.byteSize(), descriptor);
		return block;
	}

	private MethodHandle blockFunction(MemorySegment block, FunctionDescriptor descriptor)
	{
		MemorySegment invoke = block.reinterpret(BLOCK_SIZE).get(ADDRESS, BLOCK_INVOKE_OFFSET);
		return linker.downcallHandle(invoke, descriptor);
	}
}
