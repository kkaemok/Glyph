import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.*;
import org.lwjgl.util.spvc.*;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.util.spvc.Spvc.*;

/**
 * Mirrors 26.3 GlslCompiler options (Vulkan 1.2 target, auto-bind, -O0, debug info, "<ns:path>" includes) and
 * the client's SPIRV-Cross reflection (spvc_compiler_create_shader_resources) to show which uniform blocks,
 * samplers and stage interfaces a composed variant declares. See GLYPH_PHASE0_FINDINGS.md.
 * Usage: ReflectVariants <client.jar> <overrideDir|-> <shaderFile> <vsh|fsh> [DEFINE[=VALUE] ...]
 * Optional research tool: needs LWJGL (lwjgl, lwjgl-shaderc, lwjgl-spvc + natives) on the classpath and a
 * client jar for <minecraft:...> includes. overrideDir supplies assets/<ns>/shaders/include files first.
 * -Dprobe.name=<id> changes the main source name (default minecraft:core/text).
 */
public final class ReflectVariants {
    public static void main(String[] args) throws Exception {
        ZipFile jar = new ZipFile(args[0]);
        Path overrides = args[1].equals("-") ? null : Path.of(args[1]);
        String source = Files.readString(Path.of(args[2]));
        int kind = args[3].equals("fsh") ? shaderc_fragment_shader : shaderc_vertex_shader;
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        shaderc_compile_options_set_target_env(options, 0, 4202496);
        shaderc_compile_options_set_auto_bind_uniforms(options, true);
        shaderc_compile_options_set_preserve_bindings(options, false);
        shaderc_compile_options_set_generate_debug_info(options);
        shaderc_compile_options_set_optimization_level(options, 0);
        for (int i = 4; i < args.length; i++) {
            String[] kv = args[i].split("=", 2);
            shaderc_compile_options_add_macro_definition(options, kv[0], kv.length > 1 ? kv[1] : "");
        }
        List<Long> keep = new ArrayList<>();
        ShadercIncludeResolve resolve = ShadercIncludeResolve.create((user, requested, type, requesting, depth) -> {
            String id = MemoryUtil.memASCII(requested);
            String text = readInclude(jar, overrides, id);
            ShadercIncludeResult r = ShadercIncludeResult.calloc();
            r.source_name(MemoryUtil.memUTF8(text == null ? "" : id, false));
            r.content(MemoryUtil.memUTF8(text == null ? "not found" : text, false));
            keep.add(r.address());
            return r.address();
        });
        ShadercIncludeResultRelease release = ShadercIncludeResultRelease.create((user, result) -> { });
        shaderc_compile_options_set_include_callbacks(options, resolve, release, 0L);
        String name = System.getProperty("probe.name", "minecraft:core/text");
        long result = shaderc_compile_into_spv(compiler, MemoryUtil.memUTF8(source, false), kind,
                MemoryUtil.memUTF8(name), MemoryUtil.memUTF8("main"), options);
        if (shaderc_result_get_compilation_status(result) != 0) {
            System.out.println("COMPILE_ERROR");
            System.out.println("Couldn't parse GLSL: " + shaderc_result_get_error_message(result));
            return;
        }
        ByteBuffer spv = shaderc_result_get_bytes(result);
        System.out.println("OK " + spv.remaining() + " bytes");
        reflect(spv);
    }

    private static String readInclude(ZipFile jar, Path overrides, String id) {
        int colon = id.indexOf(':');
        if (colon < 0) return null;
        String rel = "assets/" + id.substring(0, colon) + "/shaders/include/" + id.substring(colon + 1);
        try {
            if (overrides != null && Files.exists(overrides.resolve(rel))) return Files.readString(overrides.resolve(rel));
            var entry = jar.getEntry(rel);
            return entry == null ? null : new String(jar.getInputStream(entry).readAllBytes());
        } catch (Exception e) { return null; }
    }

    private static void reflect(ByteBuffer spv) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer p = stack.callocPointer(1);
            check(spvc_context_create(p)); long ctx = p.get(0);
            check(spvc_context_parse_spirv(ctx, spv.asIntBuffer(), spv.remaining() / 4, p)); long ir = p.get(0);
            check(spvc_context_create_compiler(ctx, SPVC_BACKEND_NONE, ir, SPVC_CAPTURE_MODE_TAKE_OWNERSHIP, p)); long comp = p.get(0);
            check(spvc_compiler_create_shader_resources(comp, p)); long res = p.get(0);
            Map<String, Integer> types = new LinkedHashMap<>();
            types.put("uniform_buffer", SPVC_RESOURCE_TYPE_UNIFORM_BUFFER);
            types.put("sampled_image", SPVC_RESOURCE_TYPE_SAMPLED_IMAGE);
            types.put("stage_input", SPVC_RESOURCE_TYPE_STAGE_INPUT);
            types.put("stage_output", SPVC_RESOURCE_TYPE_STAGE_OUTPUT);
            for (var e : types.entrySet()) {
                PointerBuffer list = stack.callocPointer(1);
                PointerBuffer count = stack.callocPointer(1);
                check(spvc_resources_get_resource_list_for_type(res, e.getValue(), list, count));
                SpvcReflectedResource.Buffer buf = SpvcReflectedResource.create(list.get(0), (int) count.get(0));
                List<String> names = new ArrayList<>();
                for (SpvcReflectedResource r : buf) {
                    String n = r.nameString();
                    if (e.getKey().startsWith("stage")) n += "@" + spvc_compiler_get_decoration(comp, r.id(), 30 /* Location */);
                    names.add(n);
                }
                Collections.sort(names);
                System.out.println(e.getKey() + ": " + names);
            }
            spvc_context_destroy(ctx);
        }
    }

    private static void check(int code) { if (code != 0) throw new IllegalStateException("spvc error " + code); }
}
