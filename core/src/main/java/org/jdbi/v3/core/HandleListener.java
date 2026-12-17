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
package org.jdbi.v3.core;

import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.meta.Beta;

/**
 * Allows listening to events on the {@link Handle} lifecycle.
 * <br>
 * {@link HandleListener} objects are stored in a collection class. To ensure correct operation, they should implement {@link Object#equals} and
 * {@link Object#hashCode()} to allow correct addition and deletion from the collection.
 */
public interface HandleListener {

    /**
     * A handle was created.
     *
     * @param handle The {@link Handle} object.
     */
    default void handleCreated(Handle handle) {}

    /**
     * A handle was closed. This method is only called once, even if the handle is closed multiple times.
     *
     * @param handle The {@link Handle} object.
     */
    default void handleClosed(Handle handle) {}

    /**
     * A statement was still open when its handle closed. The handle closes the statement context after this method returns.
     * <br>
     * Only statements that are attached to the handle for cleanup are reported. A statement is attached when
     * {@link org.jdbi.v3.core.statement.SqlStatements#setAttachAllStatementsForCleanup(boolean)} or
     * {@link org.jdbi.v3.core.statement.SqlStatements#setAttachCallbackStatementsForCleanup(boolean)} applies to it, or when
     * its {@code attachToHandleForCleanup()} method is called. SqlObject {@code @SqlQuery}, {@code @SqlUpdate}, {@code @SqlBatch},
     * {@code @SqlCall} and {@code @SqlScript} methods attach their statements whatever these settings are, so a leak of such a
     * statement is always reported. A statement that closed and did not run again since is not reported, also when it was
     * attached after it closed. {@link Handle#clean()} closes attached statements without a report.
     * <br>
     * Every attached statement that the code leaves to the handle is reported, also when the code does this on purpose, for example
     * with a lazy result that it does not read to the end. {@link org.jdbi.v3.core.statement.OutParameters} from
     * {@link org.jdbi.v3.core.statement.Call#invoke()} or from an {@code @SqlCall} method keep the statement open until the code
     * closes them, so unclosed {@code OutParameters} are reported with the statement type {@code Call}
     * (see {@link StatementContext#describeJdbiStatementType()}). Closed {@code OutParameters} are not reported.
     * <br>
     * An exception thrown by this method, an {@link Error} such as an {@link AssertionError} included, does not stop the handle
     * from closing its statements and its connection, and the other listeners are still called.
     * After the handle is fully closed, {@link Handle#close()} throws a {@link CloseException} that holds the exception.
     * If closing the connection throws, or if the handle has an open transaction and
     * {@link Handles#setForceEndTransactions(boolean)} is on (the default), {@link Handle#close()} throws that {@link CloseException} or
     * {@link org.jdbi.v3.core.transaction.TransactionException} instead and adds the exception from this method to it
     * as suppressed. A listener that throws thus fails on each statement that the code did not close, which suits tests of
     * code that closes all of its statements.
     * <br>
     * Jdbi does not record where a statement was created. To find it, record a stack trace in
     * {@link org.jdbi.v3.core.statement.StatementContextListener#contextCreated(StatementContext)}, remove it in
     * {@link org.jdbi.v3.core.statement.StatementContextListener#contextCleaned(StatementContext)}, and look it up here.
     * Without the removal, the recorded stack traces use more memory with each statement.
     * <br>
     * Do not create statements on the handle in this method. The connection is still open, so such a statement runs,
     * but the handle no longer cleans up its statements: a statement that this method does not close stays open after
     * the handle closed, and {@link Handle#isClean()} returns false.
     * <br>
     * This method can run while another thread closes the same statement.
     *
     * @param handle           The {@link Handle} that is closing.
     * @param statementContext The {@link StatementContext} of the statement that was not closed.
     * @since 3.56.0
     */
    @Beta
    default void statementLeaked(Handle handle, StatementContext statementContext) {}
}
