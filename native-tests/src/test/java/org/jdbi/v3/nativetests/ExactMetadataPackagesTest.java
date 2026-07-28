/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jdbi.v3.nativetests;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static java.util.stream.Collectors.toCollection;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the package list that scopes {@code --exact-reachability-metadata}.
 *
 * <p>That flag matches the package of the code performing a reflective lookup. A parent package does
 * not cover its subpackages and wildcards are rejected, so every package has to be named. A package
 * added later and not named here would silently stop being checked, which is the failure this test
 * exists to prevent: it compares the configured list against the packages actually present in the
 * source tree and fails on any difference in either direction.
 */
class ExactMetadataPackagesTest {

    private static final String CONFIGURED = "jdbi.native.exact-metadata.packages";
    private static final String REACTOR_ROOT = "jdbi.reactor.root";
    private static final Pattern SOURCE_FILE =
            Pattern.compile(".*/src/main/(?:java|kotlin)/(org/jdbi/.*)/[^/]*\\.(?:java|kt)");

    @Test
    void configuredPackagesMatchTheSourceTree() throws IOException {
        String configured = System.getProperty(CONFIGURED);
        String root = System.getProperty(REACTOR_ROOT);
        assertThat(configured)
                .describedAs("%s is not set. The surefire configuration in native-tests/pom.xml must pass it.",
                        CONFIGURED)
                .isNotNull();
        assertThat(root)
                .describedAs("%s is not set. The surefire configuration in native-tests/pom.xml must pass it.",
                        REACTOR_ROOT)
                .isNotNull();

        assertThat(scanSourceTree(Path.of(root)))
                .describedAs("Packages named in %s must match the source tree exactly. Regenerate the"
                        + " property in internal/build/pom.xml when adding or removing a package.",
                        CONFIGURED)
                .isEqualTo(split(configured));
    }

    private static Set<String> split(String value) {
        return value == null ? new TreeSet<>() : Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(toCollection(TreeSet::new));
    }

    private static Set<String> scanSourceTree(Path root) throws IOException {
        Set<String> packages = new TreeSet<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                // build output, and hidden directories such as the git worktrees under .claude,
                // can hold a second checkout whose packages are not this build's packages
                String name = String.valueOf(dir.getFileName());
                boolean skip = !dir.equals(root) && ("target".equals(name) || name.startsWith("."));
                return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                Matcher m = SOURCE_FILE.matcher(root.relativize(file).toString().replace('\\', '/'));
                if (m.matches()) {
                    packages.add(m.group(1).replace('/', '.'));
                }
                return FileVisitResult.CONTINUE;
            }
        });
        // the demo is a standalone project, not part of the reactor
        packages.removeIf(p -> p.startsWith("org.jdbi.nativedemo"));
        return packages;
    }
}
