package dev.valkdz.spotglass.media.windows;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.ptr.ByteByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * Bare-bones COM / WinRT access through JNA: calls go straight through an object's vtable.
 * Slot numbers come from the Windows metadata (WinMetadata/*.winmd); for WinRT interfaces slots 0-5 are
 * IUnknown + IInspectable, so an interface's own methods start at slot 6.
 * Every method returns a pointer the caller owns and must {@link #release}.
 */
public final class WinRt {
    public static final int FIRST_METHOD = 6;

    private static final GUID IID_IASYNC_INFO = new GUID("{00000036-0000-0000-C000-000000000046}");
    private static final int RO_INIT_MULTITHREADED = 1;
    private static final int RPC_E_CHANGED_MODE = 0x80010106;

    // IAsyncInfo slots.
    private static final int ASYNC_GET_STATUS = 7;
    private static final int ASYNC_GET_ERROR_CODE = 8;
    private static final int ASYNC_CANCEL = 9;
    private static final int ASYNC_STARTED = 0;
    private static final int ASYNC_COMPLETED = 1;
    // IAsyncOperation<T>.GetResults.
    private static final int ASYNC_OPERATION_GET_RESULTS = 8;

    private interface Combase extends StdCallLibrary {
        Combase INSTANCE = Native.load("combase", Combase.class);

        int RoInitialize(int initType);

        int RoGetActivationFactory(Pointer activatableClassId, GUID iid, PointerByReference factory);

        int WindowsCreateString(WString source, int length, PointerByReference string);

        int WindowsDeleteString(Pointer string);

        Pointer WindowsGetStringRawBuffer(Pointer string, IntByReference length);
    }

    public static final class WinRtException extends RuntimeException {
        public WinRtException(String message) {
            super(message);
        }
    }

    private WinRt() {
    }

    /** Joins the multithreaded apartment; call once on the thread that will make every WinRT call. */
    public static void initThread() {
        int hr = Combase.INSTANCE.RoInitialize(RO_INIT_MULTITHREADED);
        if (hr < 0 && hr != RPC_E_CHANGED_MODE) {
            throw new WinRtException("RoInitialize failed: " + hex(hr));
        }
    }

    public static Pointer activationFactory(String className, GUID iid) {
        Pointer name = createString(className);
        try {
            PointerByReference factory = new PointerByReference();
            check(Combase.INSTANCE.RoGetActivationFactory(name, iid, factory), "RoGetActivationFactory " + className);
            return factory.getValue();
        } finally {
            Combase.INSTANCE.WindowsDeleteString(name);
        }
    }

    /** Calls vtable slot {@code slot} of {@code self}; {@code self} is passed as the implicit first argument. */
    public static int invoke(Pointer self, int slot, Object... args) {
        if (self == null) {
            throw new WinRtException("Call on a null COM pointer (slot " + slot + ")");
        }
        Pointer vtable = self.getPointer(0);
        Function function = Function.getFunction(vtable.getPointer((long) slot * Native.POINTER_SIZE), Function.ALT_CONVENTION);
        Object[] withSelf = new Object[args.length + 1];
        withSelf[0] = self;
        System.arraycopy(args, 0, withSelf, 1, args.length);
        return function.invokeInt(withSelf);
    }

    public static void call(Pointer self, int slot, String what, Object... args) {
        check(invoke(self, slot, args), what);
    }

    /** Calls a method whose only (out) parameter is an interface pointer; may return null. */
    public static Pointer getPointer(Pointer self, int slot, String what) {
        PointerByReference result = new PointerByReference();
        check(invoke(self, slot, result), what);
        return result.getValue();
    }

    public static int getInt(Pointer self, int slot, String what) {
        IntByReference result = new IntByReference();
        check(invoke(self, slot, result), what);
        return result.getValue();
    }

    public static boolean getBoolean(Pointer self, int slot, String what) {
        ByteByReference result = new ByteByReference();
        check(invoke(self, slot, result), what);
        return result.getValue() != 0;
    }

    public static long getLong(Pointer self, int slot, String what) {
        LongByReference result = new LongByReference();
        check(invoke(self, slot, result), what);
        return result.getValue();
    }

    /** Reads an HSTRING out parameter and frees it. Returns null for an empty string. */
    public static String getString(Pointer self, int slot, String what) {
        Pointer handle = getPointer(self, slot, what);
        if (handle == null) {
            return null;
        }
        try {
            IntByReference length = new IntByReference();
            Pointer buffer = Combase.INSTANCE.WindowsGetStringRawBuffer(handle, length);
            if (buffer == null || length.getValue() == 0) {
                return null;
            }
            return new String(buffer.getCharArray(0, length.getValue()));
        } finally {
            Combase.INSTANCE.WindowsDeleteString(handle);
        }
    }

    public static Pointer queryInterface(Pointer self, GUID iid) {
        PointerByReference result = new PointerByReference();
        int hr = invoke(self, 0, iid, result);
        return hr < 0 ? null : result.getValue();
    }

    public static void release(Pointer self) {
        if (self != null) {
            invoke(self, 2);
        }
    }

    /** Waits for an IAsyncOperation by polling its status, which avoids implementing a COM callback. */
    public static void await(Pointer operation, long timeoutMs, String what) {
        Pointer info = queryInterface(operation, IID_IASYNC_INFO);
        if (info == null) {
            throw new WinRtException(what + ": not an async operation");
        }
        // parkNanos returns at once while the interrupt flag is set, so park with it cleared and restore it after.
        boolean interrupted = Thread.interrupted();
        try {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            while (true) {
                interrupted |= Thread.interrupted();
                int status = getInt(info, ASYNC_GET_STATUS, what);
                if (status == ASYNC_COMPLETED) {
                    return;
                }
                if (status != ASYNC_STARTED) {
                    int error = getInt(info, ASYNC_GET_ERROR_CODE, what);
                    throw new WinRtException(what + " failed: " + hex(error));
                }
                if (System.nanoTime() > deadline) {
                    invoke(info, ASYNC_CANCEL);
                    throw new WinRtException(what + " timed out");
                }
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
            }
        } finally {
            release(info);
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Starts an async method (out param: the operation), waits for it and returns its pointer result. */
    public static Pointer awaitPointer(Pointer self, int slot, long timeoutMs, String what, Object... args) {
        Pointer operation = startAsync(self, slot, what, args);
        try {
            await(operation, timeoutMs, what);
            return getPointer(operation, ASYNC_OPERATION_GET_RESULTS, what);
        } finally {
            release(operation);
        }
    }

    public static boolean awaitBoolean(Pointer self, int slot, long timeoutMs, String what, Object... args) {
        Pointer operation = startAsync(self, slot, what, args);
        try {
            await(operation, timeoutMs, what);
            return getBoolean(operation, ASYNC_OPERATION_GET_RESULTS, what);
        } finally {
            release(operation);
        }
    }

    public static int awaitInt(Pointer self, int slot, long timeoutMs, String what, Object... args) {
        Pointer operation = startAsync(self, slot, what, args);
        try {
            await(operation, timeoutMs, what);
            return getInt(operation, ASYNC_OPERATION_GET_RESULTS, what);
        } finally {
            release(operation);
        }
    }

    private static Pointer startAsync(Pointer self, int slot, String what, Object... args) {
        PointerByReference operation = new PointerByReference();
        Object[] withOut = new Object[args.length + 1];
        System.arraycopy(args, 0, withOut, 0, args.length);
        withOut[args.length] = operation;
        check(invoke(self, slot, withOut), what);
        if (operation.getValue() == null) {
            throw new WinRtException(what + " returned no operation");
        }
        return operation.getValue();
    }

    public static void check(int hr, String what) {
        if (hr < 0) {
            throw new WinRtException(what + " failed: " + hex(hr));
        }
    }

    private static Pointer createString(String value) {
        PointerByReference handle = new PointerByReference();
        check(Combase.INSTANCE.WindowsCreateString(new WString(value), value.length(), handle), "WindowsCreateString");
        return handle.getValue();
    }

    private static String hex(int hr) {
        return String.format("0x%08X", hr);
    }
}
