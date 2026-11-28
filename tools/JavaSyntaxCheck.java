import javax.tools.*;
import com.sun.source.util.JavacTask;
import java.util.*;

/** Parse only: useful without Android dependencies, never a substitute for Android compilation. */
public class JavaSyntaxCheck {
    public static void main(String[] paths) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null, java.nio.charset.StandardCharsets.UTF_8)) {
            JavacTask task = (JavacTask) compiler.getTask(null, files, diagnostics,
                    Arrays.asList("-proc:none"), null, files.getJavaFileObjects(paths));
            task.parse();
            for (Diagnostic<?> d : diagnostics.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) throw new AssertionError(d.toString());
            }
        }
        System.out.println("PASS Java syntax parsing for " + paths.length + " files; no type checking or Android build claim.");
    }
}
