# Supported Java

What runs on TangNanoJVM, and what does not. Programs are compiled with
`javac --release 8`.

## Language and bytecode

- **Constants:** all constant opcodes, including `ldc`, `ldc_w` and `ldc2_w` for int, float, long and double.
- **Locals and stack:** loads and stores (including `_n` forms and `wide`), and all stack ops.
- **Arithmetic:** int add, subtract, multiply, divide, remainder, shifts, logic, `iinc`, and all long arithmetic (in Java).
- **Conversions:** all of them; `i2l`, `l2i`, `i2b`, `i2c`, `i2s` in hardware, the float/double ones in Java.
- **Floats:** `float` arithmetic, compares and conversions in a soft-float library in `tinyjvm.Rt`, rounded exactly like IEEE 754 (checked against the host JVM on 30 million operands). `double` is held as a `float` (see limitations). `Float`/`Double` print the shortest round-trip form like the JDK.
- **Control flow:** all conditional branches, `goto`, `goto_w`, `tableswitch`, `lookupswitch` (also `switch` on Strings and enums).
- **Calls:** all four invokes (virtual and interface calls through an inline cache), all returns, native methods.
- **Objects and arrays:** `new`, fields (including inherited ones), static fields with static initialisers, `checkcast`, `instanceof`, `newarray`, `anewarray`, `multianewarray` (2-4 dimensions), `arraylength`, array loads and stores of every element type.
- **Exceptions:** `athrow`, `try`/`catch`/`finally` across frames. Division by zero, null references, array bounds and failed casts throw the standard exceptions; an uncaught exception is printed like the JDK does (`Exception in thread "main" ...`).
- **Enums and `Class`:** enums (`values`, `valueOf`, `switch`, constant bodies, `getDeclaringClass`, `Class.getEnumConstants`) and a minimal `java.lang.Class` (`Foo.class`, `getClass()`, `getName`, `getSimpleName`, `isInstance`, `isInterface`, `isArray`, `getSuperclass`, `cast`).
- **Lambdas and method references:** `invokedynamic` with `LambdaMetafactory` is desugared when the classes are packed (`tools/lambdas.py`). Captures, boxing, bound and unbound method references, `Foo::new` and `int[]::new` work; `java.util.function` is in the library.

Any other opcode stops the program with a panic report on the UART
(`!PANIC code op pc`, codes in `rtl/jvm_console.v`).

## Runtime

- **Garbage collector:** mark and sweep, written in Java (`Rt`). It runs when the heap is full or on `System.gc()`. Roots are the thread stacks (scanned conservatively), statics and interned String constants; free blocks are coalesced and reused first-fit.
- **Threads:** green threads with `java.lang.Thread` (`Runnable`, `start`, `join`, `sleep`, `yield`, `interrupt`), `synchronized` blocks and methods, `wait`/`notify`. A 5 ms timer tick switches threads round robin. A stack overflow throws `StackOverflowError`, a full heap `OutOfMemoryError`.
- **Stacks:** 64K 32-bit slots in SDRAM behind a 4K-slot block-RAM cache. The main thread has 32K slots; other threads get 2304 slots by default (staggered so their stack bottoms fall on different cache lines), or the `stackSize` of `Thread(group, target, name, stackSize)` (in steps of 256 slots, at least 512; up to 31 threads).

## Library (`java/lib`)

- **`java.lang`:** `Object`, `String`, `StringBuilder`, `Integer`, `Long`, `Character`, `Boolean` (autoboxing), `Math` (including `sin`, `cos`, `tan`, `atan2`, `exp`, `log`, `pow`, `sqrt`, `random`, ...), `System.out`/`err`/`in`, `System.arraycopy`, `currentTimeMillis`/`nanoTime`, `String.format`/`printf` (`%d %x %o %s %c %b %f %e %g %n` with flags, width, precision), the common exceptions.
- **Collections:** the `java.util` classes of the TinyJVM library (Apache Harmony): `ArrayList`, `LinkedList` (also a `Deque`), `HashMap`, `LinkedHashMap`, `TreeMap`, `HashSet`, `TreeSet`, `ArrayDeque`, `Stack`, `Arrays`, `Collections` and more.
- **Files:** `java.io.File`, `FileInputStream`, `FileOutputStream` (create, overwrite, append; `PrintStream` on top), `File.delete`/`createNewFile`/`list`/`getParent` on the SD card's FAT32 volume, mounted on first use.
- **Board I/O:** an Arduino-style API (`arduino.Arduino`): `digitalWrite`/`analogWrite` (hardware PWM) to the six LEDs, `digitalRead` of the S1/S2 buttons, `pinMode`/`digitalWrite`/`digitalRead` of 16 header GPIOs (Arduino pins 8-23, weak pull-ups, open drain), `delay`, `millis`, `micros`; `arduino.Serial`. `arduino.Wire` (I2C master) is bit-banged on the GPIOs (default SDA/SCL GPIO 0/1 = pins 73/74). `arduino.SPI` (modes 0-3, MSB or LSB first, `SPISettings`/`beginTransaction`) uses the hardware SPI engine shared with the SD card, on any three header GPIOs (default SCK/MOSI/MISO GPIO 2/3/4 = pins 75/77/27), up to 13.5 MHz; buffer transfers move 4 bytes per I/O call. See `java/examples/Blink.java`.
- **Graphics (`make JVM=1 HDMI=1`):** 640 x 480 at 60 Hz on the HDMI socket, RGB565, double buffered in SDRAM, with a hardware blitter (rectangle fills, anti-aliased glyphs, clipping) and a hardware mouse cursor. `tinyjvm.gui` is the Material 3 widget toolkit of TinyJVM (buttons, cards, chips, sliders, switches, text fields, dialogs, charts, ...) with the Lato fonts; its programs (`java/examples/gui`) run unchanged in a 240 x 320 viewport in the middle of the screen (`Canvas.setViewport` for more). `tinyjvm.Video` is the low-level API.
- **Keyboard and mouse:** USB keyboard and mouse through a CH9350L module (state 2, 115200 baud) on a header GPIO: `tinyjvm.Hid` (US and German layouts, key repeat, wheel, buttons; typed text also arrives on `System.in`). The mouse drives the cursor and is the touch of the widget toolkit.
- **Serial input:** `System.in` and `arduino.Serial` read the console UART (512-byte receive FIFO in hardware).
- **Audio (not in HDMI builds):** 16-bit PCM on the board's I2S amplifier (MAX98357A), mono or stereo, 8-96 kHz (a jitter-free bit clock from its own PLL; rates are within 0.13 % for 44.1 kHz and 0.6 % for 48 kHz, see `Audio.actualRate`), played from a ring buffer in SDRAM (8192 words by default, 186 ms at 44.1 kHz stereo) that the I2S engine reads by itself, so garbage collections and SD card reads do not interrupt the sound; the writing thread gets scheduler priority while the ring runs low, and `Audio.underruns()` counts gaps. The API is `tinyjvm.Audio` or `javax.sound.sampled` (`SourceDataLine`; 8-bit, unsigned and big-endian PCM are converted in Java). See `java/examples/Tone.java`.
- **Output:** `System.out` prints UTF-8 on the UART with `\n` line ends (`java.io.PrintStream` on the native `tinyjvm.Uart.write(int)`; `tinyjvm.Out` is a smaller helper without Strings).

## Limitations

- Classes and members are matched by 32-bit hashes of their names and descriptors, not by string comparison; a hash collision would bind the wrong class or method.
- `double` works at `float` precision: a double is stored as a float in the first of its two slots (`Double.doubleToLongBits` still returns real IEEE double bits). Float arithmetic is done in Java and takes a few hundred cycles per operation.
- `static synchronized` methods lock a per-class object, not the `Class` object, so they do not exclude `synchronized (Foo.class)` blocks.
- Not supported: `invokedynamic` other than lambdas (Java 9+ string concatenation: compile with `--release 8`), `jsr`/`ret`, reflection beyond the minimal `Class`, class unloading. The element type of object arrays is not recorded: `new String[0].getClass()` is `Object[]`.
- The garbage collector does not move objects, so the heap can fragment; a collection stops all threads.
- FAT32 writing creates 8.3 names only and no directories; long names of existing files can be read and overwritten. FAT updates are written when a file is flushed or closed; a power loss before that can leave lost clusters. The FSInfo free-cluster count is marked unknown after a write.
- Wire is bit-banged: about 100 kHz. SPI runs in hardware, but byte-wise calls cost a few microseconds each in bytecode; use the buffer calls for speed.
- The board has no ADC: `analogRead` only reports the buttons (0 or full scale).
- HDMI builds have a 2.5 MB heap (the frame buffers take the top of the SDRAM), no audio (`tinyjvm.Audio` accepts the samples and drops them) and no LED dimming (`analogWrite` switches a LED on for any value but 0): the FPGA is full (86 % of the LUTs). The widget toolkit repaints only after input or every 250 ms: a repaint takes milliseconds in the interpreter. Text is anti-aliased against the colour of the last filled rectangle under it, not the actual pixels. Fonts cover Latin-1 and the euro sign.
- A GUI program's first text takes about 0.6 s: the font tables are String constants, decoded on first use.
- A stack cache miss (deep recursion, many threads) costs about 1-1.5k cycles: 32 slots are written back and refilled. Thread stacks start on different cache lines, so short thread switches do not miss.
