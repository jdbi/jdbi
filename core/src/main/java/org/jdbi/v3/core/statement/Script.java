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
package org.jdbi.v3.core.statement;

import java.util.List;

import org.antlr.v4.runtime.CharStreams;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.internal.SqlScriptParser;
import org.jdbi.v3.core.internal.SqlScriptParser.ScriptTokenHandler;

/**
 * Represents a number of SQL statements delimited by semicolon which will be executed in order in a batch statement.
 *
 * <p>A script does not send bound arguments to the database. Each statement is rendered by the template engine
 * and then passed to the driver as plain text, so a {@code :name} placeholder reaches the database unchanged.
 * Arguments bound on a script are used only by {@link #defineNamedBindings()}. To bind arguments,
 * run each statement as its own {@link Update}, or group several updates in one transaction.
 *
 * <p>A script renders its SQL with its own configuration, and runs the statements with the configuration of its
 * {@link Handle}. To change, for example, what telemetry records for the statements, configure the {@code Handle}
 * or the {@code Jdbi}.
 */
public class Script extends SqlStatement<Script> {
    private final boolean requireSemicolon;

    public Script(Handle handle, CharSequence sql) {
        super(handle, sql);
        this.requireSemicolon = handle.getConfig(SqlStatements.class).isScriptStatementsNeedSemicolon();
    }

    /**
     * Backwards compatible constructor that takes an explicit string argument.
     *
     * @see Script#Script(Handle, CharSequence)
     */
    public Script(Handle handle, String sql) {
        super(handle, sql);
        this.requireSemicolon = handle.getConfig(SqlStatements.class).isScriptStatementsNeedSemicolon();
    }

    /**
     * Execute this script in a batch statement
     *
     * @return an array of ints which are the results of each statement in the script
     */
    public int[] execute() {
        try (Script ignored = this; Batch b = getHandle().createBatch()) {
            try {
                getStatements().forEach(b::add);
                return b.execute();
            } catch (Exception | Error e) {
                recordFailure(b.getContext(), e);
                throw e;
            }
        }
    }

    /**
     * Execute this script as a set of separate statements
     */
    public void executeAsSeparateStatements() {
        try (Script ignored = this) {
            try {
                for (String s : getStatements()) {
                    try (Update update = getHandle().createUpdate(s)) {
                        try {
                            update.execute();
                        } catch (Exception | Error e) {
                            recordFailure(update.getContext(), e);
                            throw e;
                        }
                    }
                }
            } catch (Exception | Error e) {
                getContext().recordFailure(e);
                throw e;
            }
        }
    }

    // The statement records the exception of the driver, which an exception handler can replace before it reaches the script.
    private void recordFailure(final StatementContext statementContext, final Throwable thrown) {
        final Throwable failure = statementContext.getFailure();
        getContext().recordFailure(failure == null ? thrown : failure);
    }

    /**
     * Locate the Script and split it into statements.
     * @return the split statements
     */
    public List<String> getStatements() {
        return splitToStatements(getConfig(SqlStatements.class).preparedRender(getSql(), getContext()));
    }

    private List<String> splitToStatements(String script) {
        ScriptTokenHandler scriptTokenHandler = new ScriptTokenHandler(this.requireSemicolon);
        String lastStatement = new SqlScriptParser(scriptTokenHandler)
            .parse(CharStreams.fromString(script));

        return scriptTokenHandler.addStatement(lastStatement);
    }
}
