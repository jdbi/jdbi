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

import java.sql.SQLException;

/**
 * SqlLoggers receive query data before and after a query is executed, and after its execution has failed.
 * <p>
 * "Execution" is only the call that executes the JDBC statement. A SqlLogger does not see every problem that a query can have:
 * <ul>
 *     <li>No method is called if Jdbi can not get as far as executing the statement, e.g. because rendering or parsing the SQL, creating the JDBC statement, or binding an argument failed.</li>
 *     <li>Whether SQL that the database rejects is logged depends on the JDBC driver. Some drivers check the SQL when the statement is created, so that no method is called. With other drivers the execution fails, and {@link #logException} is called.</li>
 *     <li>{@link #logException} is not called for a problem that occurs after the execution, e.g. when reading or mapping the results.</li>
 * </ul>
 * Jdbi throws an exception in all of these cases, also if {@link #logException} was called. Handle that exception to find out about every problem.
 * <p>
 * A batch is one execution, no matter how many statements or rows it contains.
 * <p>
 * Defined attributes (see {@link SqlStatement#define(String, Object)}) and bound {@link org.jdbi.v3.core.argument.Argument}s (see {@link SqlStatement#bind(String, Object)}) are available on the {@link StatementContext}, along with timing information using {@link java.time.Instant}s. It's recommendable to use {@link java.time.temporal.ChronoUnit#between} to measure elapsed time in your unit of choice, as in {@link StatementContext#getElapsedTime}.
 *
 * Note that if you {@code bind} an {@link org.jdbi.v3.core.argument.Argument} instance directly, it must implement {@link Object#toString} if you want to be able to log it in any meaningful way. You can also implement log censorship that way, e.g. to hide sensitive content like passwords.
 */
public interface SqlLogger {
    SqlLogger NOP_SQL_LOGGER = new SqlLogger() {};

    /**
     * Will be called directly before a query is executed, when the JDBC statement was created and all arguments are bound. Note that no timing information will be available in the {@link StatementContext} yet.
     *
     * @param context the statement context
     */
    default void logBeforeExecution(StatementContext context) {}

    /**
     * Will be called after a query has been executed, before any results are read. The {@link StatementContext} will contain a start {@link StatementContext#getExecutionMoment} and end {@link StatementContext#getCompletionMoment} time.
     *
     * @param context the statement context
     */
    default void logAfterExecution(StatementContext context) {}

    /**
     * Will be called after the execution of a query has failed. The {@link StatementContext} will contain a start {@link StatementContext#getExecutionMoment} and failure {@link StatementContext#getExceptionMoment} time.
     *
     * @param context the statement context
     * @param ex the exception
     */
    default void logException(StatementContext context, SQLException ex) {}
}
