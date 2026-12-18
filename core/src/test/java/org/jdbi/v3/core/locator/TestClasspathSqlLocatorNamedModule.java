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
package org.jdbi.v3.core.locator;

import java.io.InputStream;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code init.sql} beside a class in a named module is in a package named after the class. The module must
 * open that package to Jdbi.
 */
@DisabledInNativeImage // native image has no javac and cannot define a module layer at run time
public class TestClasspathSqlLocatorNamedModule {

    private static final String MODULE_NAME = "org.jdbi.locator.jpmstest";
    private static final String CLASS_NAME = MODULE_NAME + ".NamedModuleSql";
    private static final String RESOURCE_PACKAGE = CLASS_NAME;
    private static final String RESOURCE_PATH = CLASS_NAME.replace('.', '/') + "/init.sql";
    private static final String INIT_SQL = "select 1 -- one\n";

    @TempDir
    Path tempDir;

    @Test
    public void testClosedPackageNamesThePackageToOpen() throws Exception {
        Class<?> type = loadNamedModuleClass(Opens.NONE, false);
        assertThat(type.getModule().isNamed()).isTrue();
        assertThat(type.getModule().getPackages()).contains(RESOURCE_PACKAGE);

        assertThatThrownBy(() -> ClasspathSqlLocator.create().locate(type, "init"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(RESOURCE_PATH)
                .hasMessageContaining("open package " + RESOURCE_PACKAGE + " to ");
    }

    @Test
    public void testPackageOpenToJdbi() throws Exception {
        assertOpenToJdbi(loadNamedModuleClass(Opens.TO_JDBI, false));
    }

    @Test
    public void testPackageOpenToJdbiInJar() throws Exception {
        assertOpenToJdbi(loadNamedModuleClass(Opens.TO_JDBI, true));
    }

    @Test
    public void testPackageOpenToAllModules() throws Exception {
        Class<?> type = loadNamedModuleClass(Opens.ALL, false);
        assertThat(type.getModule().isOpen(RESOURCE_PACKAGE)).isTrue();

        assertThat(ClasspathSqlLocator.create().locate(type, "init")).isEqualTo(INIT_SQL);
        assertThat(ClasspathSqlLocator.create().getResource(type.getClassLoader(), RESOURCE_PATH)).isEqualTo(INIT_SQL);
    }

    @Test
    public void testNamedModuleLookupIsCached() throws Exception {
        Class<?> type = loadNamedModuleClass(Opens.TO_JDBI, false);
        ClasspathSqlLocator locator = ClasspathSqlLocator.create();

        assertThat(locator.locate(type, "init")).isEqualTo(INIT_SQL);
        Files.delete(tempDir.resolve("mod").resolve(RESOURCE_PATH));
        assertThat(locator.locate(type, "init")).isEqualTo(INIT_SQL);
    }

    private static void assertOpenToJdbi(Class<?> type) throws Exception {
        assertThat(type.getModule().isOpen(RESOURCE_PACKAGE, ClasspathSqlLocator.class.getModule())).isTrue();
        assertThat(type.getModule().isOpen(RESOURCE_PACKAGE)).isFalse();
        try (InputStream classLoaderStream = type.getClassLoader().getResourceAsStream(RESOURCE_PATH)) {
            assertThat(classLoaderStream).isNull();
        }

        assertThat(ClasspathSqlLocator.create().locate(type, "init")).isEqualTo(INIT_SQL);
        assertThat(ClasspathSqlLocator.removingComments().locate(type, "init"))
                .startsWith("select 1")
                .doesNotContain("--")
                .doesNotContain("one");
    }

    private enum Opens { NONE, TO_JDBI, ALL }

    private Class<?> loadNamedModuleClass(Opens opens, boolean asJar) throws Exception {
        Path moduleDir = compileNamedModule(tempDir, opens == Opens.ALL);
        Path modulePath = asJar ? jar(moduleDir) : moduleDir;
        Configuration configuration = ModuleLayer.boot().configuration()
                .resolve(ModuleFinder.of(modulePath), ModuleFinder.of(), Set.of(MODULE_NAME));
        ModuleLayer.Controller controller = ModuleLayer.defineModulesWithOneLoader(
                configuration, List.of(ModuleLayer.boot()), ClassLoader.getSystemClassLoader());
        Module module = controller.layer().findModule(MODULE_NAME).orElseThrow();
        if (opens == Opens.TO_JDBI) {
            controller.addOpens(module, RESOURCE_PACKAGE, ClasspathSqlLocator.class.getModule());
        }
        return controller.layer().findLoader(MODULE_NAME).loadClass(CLASS_NAME);
    }

    private Path jar(Path moduleDir) {
        Path jarFile = tempDir.resolve(MODULE_NAME + ".jar");
        java.util.spi.ToolProvider jarTool = java.util.spi.ToolProvider.findFirst("jar").orElseThrow();
        int exitCode = jarTool.run(System.out, System.err, "--create", "--file", jarFile.toString(), "-C", moduleDir.toString(), ".");
        assertThat(exitCode).isZero();
        return jarFile;
    }

    private static Path compileNamedModule(Path tempDir, boolean opensResourcePackage) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("JDK compiler is required to host the named-module test");
        }

        Path sourceRoot = tempDir.resolve("src").resolve(MODULE_NAME);
        Path packageDir = sourceRoot.resolve("org/jdbi/locator/jpmstest");
        Files.createDirectories(packageDir);
        String opensDirective = opensResourcePackage ? "opens " + RESOURCE_PACKAGE + ";\n" : "";
        Files.writeString(sourceRoot.resolve("module-info.java"), "module " + MODULE_NAME + " {\n" + opensDirective + "}\n", StandardCharsets.UTF_8);
        Files.writeString(packageDir.resolve("NamedModuleSql.java"), """
                package org.jdbi.locator.jpmstest;

                public class NamedModuleSql {}
                """, StandardCharsets.UTF_8);

        Path moduleDir = tempDir.resolve("mod");
        Files.createDirectories(moduleDir);
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            fileManager.setLocation(StandardLocation.CLASS_OUTPUT, List.of(moduleDir.toFile()));
            Iterable<? extends JavaFileObject> units = fileManager.getJavaFileObjects(
                    sourceRoot.resolve("module-info.java").toFile(),
                    packageDir.resolve("NamedModuleSql.java").toFile());
            Boolean compiled = compiler.getTask(null, fileManager, diagnostics, List.of("--release", "17"), null, units).call();
            if (!Boolean.TRUE.equals(compiled)) {
                throw new IllegalStateException("named-module test failed to compile: " + diagnostics.getDiagnostics());
            }
        }

        Path sqlDir = moduleDir.resolve("org/jdbi/locator/jpmstest/NamedModuleSql");
        Files.createDirectories(sqlDir);
        Files.writeString(sqlDir.resolve("init.sql"), INIT_SQL, StandardCharsets.UTF_8);
        return moduleDir;
    }
}
