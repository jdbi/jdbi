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
package org.jdbi.v3.core.internal;

import java.util.function.BooleanSupplier;

import org.jdbi.v3.core.statement.Cleanable;
import org.jdbi.v3.core.statement.StatementContext;

import static java.util.Objects.requireNonNull;

/**
 * Closes a statement context that is attached to a handle for cleanup. The handle uses this type to tell attached
 * statements apart from its other cleanables.
 */
public final class AttachedStatementCleanable implements Cleanable {

    private final StatementContext context;
    private final BooleanSupplier statementOpen;

    public AttachedStatementCleanable(StatementContext context, BooleanSupplier statementOpen) {
        this.context = requireNonNull(context, "context is null");
        this.statementOpen = requireNonNull(statementOpen, "statementOpen is null");
    }

    public StatementContext getContext() {
        return context;
    }

    /**
     * Returns false if the statement closed and did not run again since, for example when another thread closed it
     * after the handle started to close, or when it was attached after it closed.
     */
    public boolean isStatementOpen() {
        return statementOpen.getAsBoolean();
    }

    @Override
    public void close() {
        context.close();
    }

    @Override
    public String toString() {
        return "AttachedStatementCleanable[" + context + "]";
    }
}
