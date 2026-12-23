package alsderda.advancednodes.patches;

import net.neoforged.neoforgespi.transformation.ClassProcessorProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The fixes and performance improvements Advanced Nodes brings to Nodeworks. The build turns
 * {@code patches/*.patch} into the Nodeworks classes that come out different, and these
 * processors load them in place of the ones in the player's Nodeworks jar.
 */
public final class NodeworksPatches implements ClassProcessorProvider {

    private static final String DIR = "/nodeworks-patches/";

    @Override
    public void createProcessors(Context context, Collector collector) {
        Index index = Index.read();
        collector.add(new PatchProcessor(index));
        collector.add(new AddedClassMixins(index));
    }

    /**
     * @param changed Nodeworks class name to the SHA-256 of the class it replaces
     * @param added   classes that only exist in the patches
     * @param packages those of the added classes that Nodeworks' jar doesn't have
     */
    record Index(Map<String, String> changed, Set<String> added, Set<String> packages) {

        private static Index read() {
            Map<String, String> changed = new HashMap<>();
            Set<String> added = new HashSet<>();
            Set<String> packages = new HashSet<>();
            try (InputStream in = open("index.txt");
                 BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                    String[] entry = line.split(" ");
                    if (entry[0].equals("added")) added.add(entry[1]);
                    else if (entry[0].equals("package")) packages.add(entry[1]);
                    else changed.put(entry[1], entry[0]);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return new Index(Map.copyOf(changed), Set.copyOf(added), Set.copyOf(packages));
        }

        byte[] classBytes(String className) {
            try (InputStream in = open("classes/" + className.replace('.', '/') + ".class")) {
                return in.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static InputStream open(String path) throws IOException {
            InputStream in = NodeworksPatches.class.getResourceAsStream(DIR + path);
            if (in == null) throw new IOException("Missing from the Advanced Nodes jar: " + DIR + path);
            return in;
        }
    }
}
