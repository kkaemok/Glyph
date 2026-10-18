import java.nio.file.*;
import java.util.*;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL33C.*;
import static org.lwjgl.glfw.GLFW.*;

/** Link real expanded shader sources against the matching Minecraft client's vertex formats.
 * Supply that client JAR and its libraries, including LWJGL OpenGL/GLFW and platform natives.
 * This deliberately uses OpenGL's name binding, not ShaderC's automatic location mapping.
 */
public final class ValidateTextBindings {
    private static int compile(Path path, int type) throws Exception {
        int shader = glCreateShader(type);
        glShaderSource(shader, Files.readString(path));
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE)
            throw new AssertionError(path + ": " + glGetShaderInfoLog(shader));
        return shader;
    }

    private static List<String> attributes(Object pipeline) throws Exception {
        Object format;
        try { format = pipeline.getClass().getMethod("getVertexFormatBinding", int.class).invoke(pipeline, 0); }
        catch (NoSuchMethodException legacy) { format = pipeline.getClass().getMethod("getVertexFormat").invoke(pipeline); }
        try {
            @SuppressWarnings("unchecked")
            List<String> names = (List<String>) format.getClass().getMethod("getElementAttributeNames").invoke(format);
            return names;
        } catch (NoSuchMethodException modern) {
            List<?> elements = (List<?>) format.getClass().getMethod("getElements").invoke(format);
            List<String> names = new ArrayList<>();
            for (Object element : elements) names.add((String) element.getClass().getMethod("name").invoke(element));
            return names;
        }
    }

    public static void main(String[] args) throws Exception {
        if (!glfwInit()) throw new IllegalStateException("GLFW initialization failed");
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        long window = glfwCreateWindow(16, 16, "Glyph shader binding validation", 0, 0);
        if (window == 0) throw new IllegalStateException("Hidden GL context creation failed");
        int failures = 0, checks = 0;
        try {
            glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println("Driver: " + glGetString(GL_RENDERER) + "; " + glGetString(GL_VERSION));
            Class<?> pipelines = Class.forName("net.minecraft.client.renderer.RenderPipelines");
            Path directory = Path.of(args[0]);
            String version = args[1];
            Map<String,String> variants = Map.of("gui", "GUI_TEXT", "grayscale", "GUI_TEXT_GRAYSCALE",
                "world", "TEXT", "see_through", "TEXT_SEE_THROUGH");
            for (var variant : variants.entrySet()) {
                Object pipeline;
                try { pipeline = pipelines.getField(variant.getValue()).get(null); }
                catch (NoSuchFieldException absent) { continue; }
                List<String> names = attributes(pipeline);
                for (String mode : List.of("normal", "hide_exp")) {
                    String stem = version + "_" + variant.getKey() + "_" + mode;
                    int vertex = compile(directory.resolve(stem + ".vsh"), GL_VERTEX_SHADER);
                    int fragment = compile(directory.resolve(stem + ".fsh"), GL_FRAGMENT_SHADER);
                    int program = glCreateProgram();
                    try {
                        glAttachShader(program, vertex); glAttachShader(program, fragment);
                        for (int i = 0; i < names.size(); i++) glBindAttribLocation(program, i, names.get(i));
                        glLinkProgram(program);
                        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE)
                            throw new AssertionError(stem + ": " + glGetProgramInfoLog(program));
                        for (int i = 0; i < names.size(); i++) {
                            int location = glGetAttribLocation(program, names.get(i));
                            if (location < 0) continue; // Inactive inputs need no binding.
                            checks++;
                            if (location != i) {
                                failures++;
                                System.out.println("FAIL " + stem + " " + names.get(i) + ": pipeline=" + i + " shader=" + location);
                            }
                        }
                        System.out.println("Linked " + stem + " " + names);
                    } finally { glDeleteProgram(program); glDeleteShader(vertex); glDeleteShader(fragment); }
                }
            }
        } finally { glfwDestroyWindow(window); glfwTerminate(); }
        if (checks == 0) throw new AssertionError("No native pipeline bindings were checked");
        System.out.println("Native text bindings: " + checks + " checked, " + failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
