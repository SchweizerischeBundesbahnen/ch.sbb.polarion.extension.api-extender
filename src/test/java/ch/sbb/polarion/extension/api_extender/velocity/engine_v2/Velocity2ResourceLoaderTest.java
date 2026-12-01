package ch.sbb.polarion.extension.api_extender.velocity.engine_v2;

import org.apache.velocity.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class Velocity2ResourceLoaderTest {

    private final Velocity2ResourceLoader loader = new Velocity2ResourceLoader();

    @Test
    void nestedSourceRestoresOuterSource() {
        String result = loader.withResources(name -> "outer " + name, () -> {
            String inner = loader.withResources(name -> "inner " + name, () -> read("a.vm"));
            return inner + " / " + read("a.vm");
        });
        assertEquals("inner a.vm / outer a.vm", result);
        assertThrows(ResourceNotFoundException.class, () -> read("a.vm"));
    }

    @Test
    void withoutSourceNoFileIsFound() {
        assertThrows(ResourceNotFoundException.class, () -> read("a.vm"));
        assertThrows(ResourceNotFoundException.class, () -> loader.withResources(null, () -> read("a.vm")));
        assertThrows(ResourceNotFoundException.class, () -> loader.withResources(name -> "x", () -> read(null)));
    }

    @Test
    void filesNeverChangeDuringRendering() {
        assertFalse(loader.isSourceModified(null));
        assertEquals(0, loader.getLastModified(null));
    }

    private String read(String name) {
        try (Reader reader = loader.getResourceReader(name, StandardCharsets.UTF_8.name())) {
            return new BufferedReader(reader).readLine();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
