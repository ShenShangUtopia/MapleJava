import com.maplecraft.ButtonKeyState;
import com.maplecraft.DownloadNavigation;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

public final class InputStateTest {
    public static void main(String[] args) {
        ButtonKeyState state = new ButtonKeyState();
        List<String> output = new ArrayList<>();
        BiConsumer<Integer, Boolean> sink = (key, pressed) -> output.add(key + ":" + pressed);
        state.send(List.of(17, 31), true, sink);
        state.send(List.of(17), false, sink);
        state.releaseAll(sink);
        state.releaseAll(sink);
        if (!output.equals(List.of("17:true", "31:true", "17:false", "31:false")) || !state.held().isEmpty()) {
            throw new AssertionError(output);
        }

        output.clear();
        Object latched = new Object();
        Object tap = new Object();
        state.send(latched, List.of(17), true, sink);
        state.send(tap, List.of(17), true, sink);
        state.send(tap, List.of(17), false, sink);
        if (!state.held().contains(17) || !output.equals(List.of("17:true"))) {
            throw new AssertionError("tap released a latched key: " + output);
        }
        state.send(latched, List.of(17), false, sink);
        if (!output.equals(List.of("17:true", "17:false")) || !state.held().isEmpty()) {
            throw new AssertionError("latch release: " + output);
        }

        for (int page = 15010; page <= 15016; page++) {
            if (DownloadNavigation.page(page) != page) throw new AssertionError(page);
        }
        try {
            DownloadNavigation.preference("bad");
            throw new AssertionError("invalid download preference accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PASS: shared event keys, independent release, cancel and download request validation");
    }
}
