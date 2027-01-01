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
package org.jdbi.v3.sqlobject;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.sql.Types;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import de.softwareforge.testing.postgres.junit5.EmbeddedPgExtension;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.junit5.SharedEmbeddedPgExtension;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.qualifier.Qualifier;
import org.jdbi.v3.core.statement.OutParameters;
import org.jdbi.v3.core.statement.UnableToExecuteStatementException;
import org.jdbi.v3.sqlobject.customizer.OutParameter;
import org.jdbi.v3.sqlobject.statement.SqlCall;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TestOutParameterAnnotation {

    @RegisterExtension
    public static SharedEmbeddedPgExtension sharedPg = new SharedEmbeddedPgExtension();

    private static EmbeddedPgExtension pg = SharedEmbeddedPgExtension.instance();

    @RegisterExtension
    public JdbiExtension pgExtension = JdbiExtension.postgres(pg)
        .withPlugin(new SqlObjectPlugin())
        .withInitializer((ds, h) -> {
            h.execute("CREATE FUNCTION set100(OUT outparam INT) AS $$ BEGIN outparam := 100; END; $$ LANGUAGE plpgsql");
            h.execute("CREATE FUNCTION swap(IN a INT, IN b INT, OUT c INT, OUT d INT) AS $$ BEGIN c := b; d := a; END; $$ LANGUAGE plpgsql");
        });

    Jdbi db;
    Handle handle;

    @BeforeEach
    void setUp() {
        db = pgExtension.getJdbi();
        handle = pgExtension.getSharedHandle();
    }

    @Test
    void testOutParameterReturnExtension() {
        db.useExtension(MyDao.class, myDao -> {
            OutParameters outParameters = myDao.callStoredProc();
            assertThat(outParameters.getInt("outparam")).isEqualTo(100);
        });
    }

    @Test
    void testOutParameterReturnOnDemand() {
        MyDao myDao = db.onDemand(MyDao.class);
        OutParameters outParameters = myDao.callStoredProc();
        assertThatThrownBy(() -> {
            assertThat(outParameters.getInt("outparam")).isEqualTo(100);
        }).isInstanceOf(UnableToExecuteStatementException.class);
    }

    @Test
    void testOutParameterReturnHandleAttach() {
        MyDao myDao = handle.attach(MyDao.class);
        OutParameters outParameters = myDao.callStoredProc();
        assertThat(outParameters.getInt("outparam")).isEqualTo(100);
    }

    @Test
    void testUseOutParameterExtension() {
        db.useExtension(MyDao.class, myDao ->
            myDao.useStoredProc(outParameters -> assertThat(outParameters.getInt("outparam")).isEqualTo(100)));
    }

    @Test
    void testUseOutParameterOnDemand() {
        MyDao myDao = db.onDemand(MyDao.class);
        myDao.useStoredProc(outParameters -> assertThat(outParameters.getInt("outparam")).isEqualTo(100));
    }

    @Test
    void testUseOutParameterHandleAttach() {
        MyDao myDao = handle.attach(MyDao.class);
        myDao.useStoredProc(outParameters -> assertThat(outParameters.getInt("outparam")).isEqualTo(100));
    }

    @Test
    void testWithOutParameterExtension() {
        db.useExtension(MyDao.class, myDao ->
            assertThat(myDao.withStoredProc((Function<OutParameters, Integer>) outParameters -> outParameters.getInt("outparam")))
                .isEqualTo(100));
    }

    @Test
    void testWithOutParameterOnDemand() {
        MyDao myDao = db.onDemand(MyDao.class);
        assertThat(myDao.withStoredProc((Function<OutParameters, Integer>) outParameters -> outParameters.getInt("outparam")))
            .isEqualTo(100);
    }

    @Test
    void testWithOutParameterHandleAttach() {
        MyDao myDao = handle.attach(MyDao.class);
        assertThat(myDao.withStoredProc((Function<OutParameters, Integer>) outParameters -> outParameters.getInt("outparam")))
            .isEqualTo(100);
    }

    @Test
    void testReturnMultipleOutParametersExtension() {
        db.useExtension(MyDao.class, myDao -> {
            OutParameters outParameters = myDao.callMultipleOutParameters(1, 9);
            assertThat(outParameters.getInt("c")).isEqualTo(9);
            assertThat(outParameters.getInt("d")).isOne();
        });
    }

    @Test
    void testReturnMultipleOutParametersOnDemandFails() {
        MyDao myDao = db.onDemand(MyDao.class);
        OutParameters outParameters = myDao.callMultipleOutParameters(1, 9);

        assertThatThrownBy(() -> {
            assertThat(outParameters.getInt("c")).isEqualTo(9);
            assertThat(outParameters.getInt("d")).isOne();
        }).isInstanceOf(UnableToExecuteStatementException.class);
    }

    @Test
    void testReturnMultipleOutParametersHandleAttach() {
        MyDao myDao = handle.attach(MyDao.class);
        OutParameters outParameters = myDao.callMultipleOutParameters(1, 9);
        assertThat(outParameters.getInt("c")).isEqualTo(9);
        assertThat(outParameters.getInt("d")).isOne();
    }

    @Test
    void testUseMultipleOutParametersExtension() {
        db.useExtension(MyDao.class, myDao -> {
            myDao.useMultipleOutParameters(1, 9, outParameters -> {
                assertThat(outParameters.getInt("c")).isEqualTo(9);
                assertThat(outParameters.getInt("d")).isOne();
            });
        });
    }

    @Test
    void testUseMultipleOutParametersOnDemand() {
        MyDao myDao = db.onDemand(MyDao.class);
        myDao.useMultipleOutParameters(1, 9, outParameters -> {
            assertThat(outParameters.getInt("c")).isEqualTo(9);
            assertThat(outParameters.getInt("d")).isOne();
        });
    }

    @Test
    void testUseMultipleOutParametersHandleAttach() {
        MyDao myDao = handle.attach(MyDao.class);
        myDao.useMultipleOutParameters(1, 9, outParameters -> {
            assertThat(outParameters.getInt("c")).isEqualTo(9);
            assertThat(outParameters.getInt("d")).isOne();
        });
    }

    @Test
    void testReturnValue() {
        MyDao onDemand = db.onDemand(MyDao.class);
        assertThat(onDemand.returnValue()).isEqualTo(100);
        assertThat(onDemand.returnOptional()).contains(100);

        MyDao attached = handle.attach(MyDao.class);
        assertThat(attached.returnValue()).isEqualTo(100);
    }

    @Test
    void testReturnQualifiedValue() {
        db.registerColumnMapper(QualifiedType.of(Integer.class).with(Negated.class), (r, i, ctx) -> -r.getInt(i));

        assertThat(db.onDemand(MyDao.class).returnNegated()).isEqualTo(-100);
        assertThat(db.onDemand(MyDao.class).returnOptionalNegated()).contains(-100);
    }

    @Test
    void testReturnValueNeedsOneOutParameter() {
        assertThatThrownBy(() -> handle.attach(TwoOutParametersDao.class).swap(1, 9))
            .hasStackTraceContaining("exactly one @OutParameter");
        assertThatThrownBy(() -> handle.attach(NoOutParameterDao.class).set100())
            .hasStackTraceContaining("exactly one @OutParameter");
    }

    @Qualifier
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Negated {}

    public interface TwoOutParametersDao {
        @SqlCall("{call swap(:a, :b, :c, :d)}")
        @OutParameter(name = "c", sqlType = Types.INTEGER)
        @OutParameter(name = "d", sqlType = Types.INTEGER)
        int swap(int a, int b);
    }

    public interface NoOutParameterDao {
        @SqlCall("{call set100(:outparam)}")
        int set100();
    }

    public interface MyDao {
        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        int returnValue();

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        Optional<Integer> returnOptional();

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        @Negated
        Integer returnNegated();

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        @Negated
        Optional<Integer> returnOptionalNegated();

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        OutParameters callStoredProc();

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        void useStoredProc(Consumer<OutParameters> consumer);

        @SqlCall("{call set100(:outparam)}")
        @OutParameter(name = "outparam", sqlType = Types.INTEGER)
        <T> T withStoredProc(Function<OutParameters, T> transformer);

        @SqlCall("{call swap(:a, :b, :c, :d)}")
        @OutParameter(name = "c", sqlType = Types.INTEGER)
        @OutParameter(name = "d", sqlType = Types.INTEGER)
        OutParameters callMultipleOutParameters(int a, int b);

        @SqlCall("{call swap(:a, :b, :c, :d)}")
        @OutParameter(name = "c", sqlType = Types.INTEGER)
        @OutParameter(name = "d", sqlType = Types.INTEGER)
        void useMultipleOutParameters(int a, int b, Consumer<OutParameters> consumer);
    }
}
