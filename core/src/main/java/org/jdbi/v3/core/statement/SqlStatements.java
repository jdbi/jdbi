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
import java.sql.Statement;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Function;

import jakarta.annotation.Nullable;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.cache.JdbiCache;
import org.jdbi.v3.core.cache.JdbiCacheBuilder;
import org.jdbi.v3.core.cache.JdbiCacheLoader;
import org.jdbi.v3.core.cache.internal.DefaultJdbiCacheBuilder;
import org.jdbi.v3.core.config.JdbiConfig;
import org.jdbi.v3.meta.Alpha;
import org.jdbi.v3.meta.Beta;

/**
 * Configuration holder for {@link SqlStatement}s.
 */
public final class SqlStatements implements JdbiConfig<SqlStatements> {

    /** The default size of the SQL template cache. */
    public static final int SQL_TEMPLATE_CACHE_SIZE = 1_000;

    private final Map<String, Object> attributes;
    private TemplateEngine templateEngine;
    private JdbiCache<StatementCacheKey, Function<StatementContext, String>> templateCache;
    private SqlParser sqlParser;
    private SqlLogger sqlLogger;
    private Integer queryTimeout;
    private volatile boolean allowUnusedBindings;
    private volatile boolean attachAllStatementsForCleanup;
    // a new object for each change of attachAllStatementsForCleanup, shared by copies, to tell an inherited value from a value set later
    private volatile Object attachAllStatementsForCleanupToken;
    private volatile boolean attachCallbackStatementsForCleanup = true;
    private volatile boolean scriptStatementsNeedSemicolon = true;
    private volatile BindListStyle bindListStyle = BindListStyle.PLAIN;
    private final Collection<StatementCustomizer> customizers;
    private final Deque<SqlExceptionHandler> exceptionHandlers;

    private final Collection<StatementContextListener> contextListeners;

    // Don't emit unlimited amounts of data via telemetry
    private volatile int jfrSqlMaxLength = 512;
    private volatile int jfrParamMaxLength = 512;

    private volatile boolean includeBindingsInTelemetry = false;

    public SqlStatements() {
        attributes = Collections.synchronizedMap(new HashMap<>());
        templateEngine = new DefinedAttributeTemplateEngine();
        sqlParser = new ColonPrefixSqlParser();
        sqlLogger = SqlLogger.NOP_SQL_LOGGER;
        queryTimeout = null;
        customizers = new CopyOnWriteArrayList<>();
        contextListeners = new CopyOnWriteArraySet<>();
        templateCache = DefaultJdbiCacheBuilder.builder().maxSize(SQL_TEMPLATE_CACHE_SIZE).build();
        exceptionHandlers = new ArrayDeque<>(0);
    }

    private SqlStatements(SqlStatements that) {
        this.attributes = Collections.synchronizedMap(that.getAttributes()); // already copied
        this.templateEngine = that.templateEngine;
        this.sqlParser = that.sqlParser;
        this.sqlLogger = that.sqlLogger;
        this.queryTimeout = that.queryTimeout;
        this.allowUnusedBindings = that.allowUnusedBindings;
        this.attachAllStatementsForCleanup = that.attachAllStatementsForCleanup;
        this.attachAllStatementsForCleanupToken = that.attachAllStatementsForCleanupToken;
        this.attachCallbackStatementsForCleanup = that.attachCallbackStatementsForCleanup;
        this.scriptStatementsNeedSemicolon = that.scriptStatementsNeedSemicolon;
        this.bindListStyle = that.bindListStyle;
        this.customizers = new CopyOnWriteArrayList<>(that.customizers);
        this.contextListeners = new CopyOnWriteArraySet<>(that.contextListeners);
        this.templateCache = that.templateCache;
        this.jfrSqlMaxLength = that.jfrSqlMaxLength;
        this.jfrParamMaxLength = that.jfrParamMaxLength;
        this.includeBindingsInTelemetry = that.includeBindingsInTelemetry;
        this.exceptionHandlers = new ArrayDeque<>(that.exceptionHandlers);
    }

    /**
     * Define an attribute for {@link StatementContext} for statements executed by Jdbi.
     *
     * @param key   the key for the attribute
     * @param value the value for the attribute
     * @return this
     */
    public SqlStatements define(String key, Object value) {
        attributes.put(key, value);
        return this;
    }

    /**
     * Defines attributes for each key/value pair in the Map.
     *
     * @param values map of attributes to define.
     * @return this
     */
    public SqlStatements defineMap(final Map<String, ?> values) {
        if (values != null) {
            attributes.putAll(values);
        }
        return this;
    }

    /**
     * Obtain the value of an attribute
     *
     * @param key the name of the attribute
     * @return the value of the attribute
     */
    public Object getAttribute(String key) {
        return attributes.get(key);
    }

    /**
     * Returns the attributes which will be applied to {@link SqlStatement SQL statements} created by Jdbi.
     *
     * @return the defined attributes.
     */
    public Map<String, Object> getAttributes() {
        return new HashMap<>(attributes);
    }

    /**
     * Provides a means for custom statement modification. Common customizations
     * have their own methods, such as {@link Query#setMaxRows(int)}
     *
     * @param customizer instance to be used to customize a statement
     * @return this
     */
    public SqlStatements addCustomizer(final StatementCustomizer customizer) {
        this.customizers.add(customizer);
        return this;
    }

    public SqlStatements addContextListener(final StatementContextListener listener) {
        this.contextListeners.add(listener);
        return this;
    }

    /**
     * Returns the {@link TemplateEngine} which renders the SQL template.
     *
     * @return the template engine which renders the SQL template prior to
     * parsing parameters.
     */
    public TemplateEngine getTemplateEngine() {
        return templateEngine;
    }

    /**
     * Sets the {@link TemplateEngine} used to render SQL for all
     * {@link SqlStatement SQL statements} executed by Jdbi. The default
     * engine replaces <code>&lt;name&gt;</code>-style tokens
     * with attributes {@link StatementContext#define(String, Object) defined}
     * on the statement context.
     *
     * @param templateEngine the new template engine.
     * @return this
     */
    public SqlStatements setTemplateEngine(TemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
        return this;
    }

    /**
     * Sets the cache used to avoid repeatedly parsing SQL statements.
     *
     * @param cacheBuilder the cache builder to use to create the cache.
     * @return this
     */
    @Beta
    public SqlStatements setTemplateCache(JdbiCacheBuilder cacheBuilder) {
        templateCache = cacheBuilder.build();
        return this;
    }

    public SqlParser getSqlParser() {
        return sqlParser;
    }

    /**
     * Sets the {@link SqlParser} used to parse parameters in SQL statements
     * executed by Jdbi. The default parses colon-prefixed named parameter
     * tokens, e.g. <code>:name</code>.
     *
     * @param sqlParser the new SQL parser.
     * @return this
     */
    public SqlStatements setSqlParser(SqlParser sqlParser) {
        this.sqlParser = sqlParser;
        return this;
    }

    /**
     * @return the timing collector
     * @deprecated use {@link #getSqlLogger} instead
     */
    @Deprecated(since = "3.2.0", forRemoval = true)
    public TimingCollector getTimingCollector() {
        return (elapsed, ctx) -> sqlLogger.logAfterExecution(ctx);
    }

    /**
     * Sets the {@link TimingCollector} used to collect timing about the {@link SqlStatement SQL statements} executed
     * by Jdbi. The default collector does nothing.
     *
     * @param timingCollector the new timing collector
     * @return this
     * @deprecated use {@link #setSqlLogger} instead
     */
    @Deprecated(since = "3.2.0", forRemoval = true)
    public SqlStatements setTimingCollector(TimingCollector timingCollector) {
        this.sqlLogger = timingCollector == null ? SqlLogger.NOP_SQL_LOGGER : new SqlLogger() {
            @Override
            public void logAfterExecution(StatementContext context) {
                timingCollector.collect(context.getElapsedTime(ChronoUnit.NANOS), context);
            }
        };
        return this;
    }

    /**
     * Returns the current logger.
     * @return A {@link SqlLogger} instance
     */
    public SqlLogger getSqlLogger() {
        return sqlLogger;
    }

    /**
     * Sets a {@link SqlLogger} instance to log all SQL operations.
     * @param sqlLogger The logger. Using <code>null</code> turns off all logging
     * @return this
     */
    public SqlStatements setSqlLogger(SqlLogger sqlLogger) {
        this.sqlLogger = sqlLogger == null ? SqlLogger.NOP_SQL_LOGGER : sqlLogger;
        return this;
    }

    @Beta
    public Integer getQueryTimeout() {
        return queryTimeout;
    }

    /**
     * Jdbi does not implement its own timeout mechanism: it simply calls {@link java.sql.Statement#setQueryTimeout}, leaving timeout handling to your jdbc
     * driver.
     *
     * @param seconds the time in seconds to wait for a query to complete; 0 to disable the timeout; null to leave it at defaults (i.e. Jdbi will not call
     *                {@code setQueryTimeout(int)})
     * @return this
     */
    @Beta
    public SqlStatements setQueryTimeout(@Nullable Integer seconds) {
        if (seconds != null && seconds < 0) {
            throw new IllegalArgumentException("queryTimeout must not be < 0");
        }
        this.queryTimeout = seconds;
        return this;
    }

    public boolean isUnusedBindingAllowed() {
        return allowUnusedBindings;
    }

    /**
     * Controls the checks for unused bindings. By default, Jdbi rejects bindings
     * for statements with no parameters. For statements with positional parameters,
     * it also rejects extra positional arguments.
     * <p>
     * For statements with named parameters, Jdbi looks up each required name
     * and ignores extra names regardless of this setting.
     *
     * @param unusedBindingAllowed whether to allow unused bindings (default {@code false})
     * @return this
     * @see org.jdbi.v3.core.argument.Argument
     */
    public SqlStatements setUnusedBindingAllowed(boolean unusedBindingAllowed) {
        this.allowUnusedBindings = unusedBindingAllowed;
        return this;
    }

    /**
     * If true, all statements created on a {@link Handle} are attached to it for cleanup. A statement reads this setting from its own configuration.
     * If that configuration inherits the value unchanged from the {@link Jdbi} configuration, the statement uses the value of its handle instead, see
     * {@link Handle#isAttachAllStatementsForCleanup()}. In the handle of a Jdbi callback method, this setting has the value of
     * {@link #isAttachCallbackStatementsForCleanup()}.
     *
     * @return True if statements are attached to their handle for cleanup
     *
     * @since 3.38.0
     */
    public boolean isAttachAllStatementsForCleanup() {
        return attachAllStatementsForCleanup;
    }

    /**
     * Sets whether all statements created on a {@link Handle} are attached to it for cleanup.
     * This can be useful when mostly short-lived handles are used because closing the handle will now clean up all outstanding resources from
     * any statement. The default is false.
     *
     * @param attachAllStatementsForCleanup If true, all statements are automatically attached to the Handle
     *
     * @since 3.38.0
     */
    @Beta
    public void setAttachAllStatementsForCleanup(boolean attachAllStatementsForCleanup) {
        this.attachAllStatementsForCleanup = attachAllStatementsForCleanup;
        this.attachAllStatementsForCleanupToken = new Object();
    }

    // The methods of an on-demand or withExtension extension derive their configuration from the Jdbi configuration before their handle
    // opens, so only the handle has the callback value. A value set after the Jdbi configuration, for example in an extension method, wins.
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    boolean isAttachAllStatementsForCleanup(Handle handle) {
        if (attachAllStatementsForCleanupToken == handle.getJdbi().getConfig(SqlStatements.class).attachAllStatementsForCleanupToken) {
            return handle.isAttachAllStatementsForCleanup();
        }
        return attachAllStatementsForCleanup;
    }

    /**
     * If true, statements created within {@link Jdbi#withHandle}, {@link Jdbi#useHandle}, {@link Jdbi#inTransaction}, {@link Jdbi#useTransaction},
     * {@link Jdbi#withExtension}, {@link Jdbi#useExtension} and the methods of an {@link Jdbi#onDemand} extension
     * will be attached to the {@link Handle} object in the callback for cleanup.
     *
     * @return True if statements are attached to their handle within Jdbi callbacks
     *
     * @since 3.38.0
     */
    public boolean isAttachCallbackStatementsForCleanup() {
        return attachCallbackStatementsForCleanup;
    }

    /**
     * If true, script statements parsed by a {@link Script} object will have a trailing semicolon. Some
     * databases (e.g. Oracle) require that trailing semicolon while others (e.g. MySQL) do not and may consider
     * it a syntax error. If executing a script against the database results in syntax errors that point at semicolons,
     * change the value of this setting.
     * <br>
     * The default setting is {@code true} for historical reasons.
     *
     * @param scriptStatementsNeedSemicolon If true, parsed statements will have a trailing semicolon.
     *
     * @since 3.43.0
     */
    public void setScriptStatementsNeedSemicolon(boolean scriptStatementsNeedSemicolon) {
        this.scriptStatementsNeedSemicolon = scriptStatementsNeedSemicolon;
    }

    /**
     * If true, script statements parsed by a {@link Script} object will have a trailing semicolon. Some
     * databases (e.g. Oracle) require that trailing semicolon while others (e.g. MySQL) do not and may consider
     * it a syntax error. If executing a script against the database results in syntax errors that point at semicolons,
     * change the value of this setting.
     *
     * @return True if parsed statements will have a trailing semicolon.
     *
     * @since 3.43.0
     */
    public boolean isScriptStatementsNeedSemicolon() {
        return scriptStatementsNeedSemicolon;
    }

    /**
     * Sets whether statements created within the {@link Jdbi#withHandle}, {@link Jdbi#useHandle}, {@link Jdbi#inTransaction}, {@link Jdbi#useTransaction},
     * {@link Jdbi#withExtension} and {@link Jdbi#useExtension} callback methods, and within the methods of an {@link Jdbi#onDemand} extension, are attached to
     * the {@link Handle} of the callback and cleaned up when that handle closes. The default is true.

     * @param attachCallbackStatementsForCleanup If true, statements created within the Jdbi callbacks are attached to the handle
     *
     * @since 3.38.0
     */
    public void setAttachCallbackStatementsForCleanup(boolean attachCallbackStatementsForCleanup) {
        this.attachCallbackStatementsForCleanup = attachCallbackStatementsForCleanup;
    }

    /**
     * Returns how {@link SqlStatement#bindList} renders the bound parameter names. Defaults to {@link BindListStyle#PLAIN}.
     *
     * @return the current {@link BindListStyle}
     */
    @Alpha
    public BindListStyle getBindListStyle() {
        return bindListStyle;
    }

    /**
     * Sets how {@link SqlStatement#bindList} renders the bound parameter names into the defined attribute.
     * {@link BindListStyle#ROWS} wraps each element in parentheses, which is the syntax the SQL {@code VALUES}
     * list constructor requires:
     * <pre>
     * handle.createQuery("select id from (values &lt;ids&gt;) as t(id)")
     *     .configure(SqlStatements.class, c -&gt; c.setBindListStyle(BindListStyle.ROWS))
     *     .bindList("ids", 1, 2, 3)
     * </pre>
     * The style must match the SQL around each attribute, so set it on the statement as above rather than on the
     * {@link org.jdbi.v3.core.Jdbi} or {@link org.jdbi.v3.core.Handle}, unless every {@code bindList} attribute
     * uses the same form.
     *
     * @param bindListStyle the {@link BindListStyle} to use
     * @return this
     */
    @Alpha
    public SqlStatements setBindListStyle(BindListStyle bindListStyle) {
        this.bindListStyle = Objects.requireNonNull(bindListStyle, "bindListStyle");
        return this;
    }

    /**
     * The maximum length of the rendered SQL that JFR events and OpenTelemetry spans record.
     */
    @Beta
    public SqlStatements setJfrSqlMaxLength(final int jfrSqlMaxLength) {
        this.jfrSqlMaxLength = jfrSqlMaxLength;
        return this;
    }

    /**
     * The maximum length of the rendered SQL that JFR events and OpenTelemetry spans record.
     */
    @Beta
    public int getJfrSqlMaxLength() {
        return jfrSqlMaxLength;
    }

    /**
     * Whether JFR events and OpenTelemetry spans record the values of bound arguments.
     *
     * @return true if telemetry records bound argument values
     * @see #setIncludeBindingsInTelemetry(boolean)
     */
    @Beta
    public boolean getIncludeBindingsInTelemetry() {
        return includeBindingsInTelemetry;
    }

    /**
     * The maximum length of the rendered parameters that JFR events record,
     * and of each parameter value that OpenTelemetry spans record.
     */
    @Beta
    public SqlStatements setJfrParamMaxLength(final int jfrParamMaxLength) {
        this.jfrParamMaxLength = jfrParamMaxLength;
        return this;
    }

    /**
     * The maximum length of the rendered parameters that JFR events record,
     * and of each parameter value that OpenTelemetry spans record.
     */
    @Beta
    public int getJfrParamMaxLength() {
        return jfrParamMaxLength;
    }

    /**
     * Set whether JFR events and OpenTelemetry spans record the values of bound arguments.
     * The default is false, because bound values often contain personal data or secrets,
     * and a trace backend usually has more readers and a different retention policy than the database.
     *
     * @param includeBindingsInTelemetry true to record bound argument values
     * @return this
     */
    public SqlStatements setIncludeBindingsInTelemetry(boolean includeBindingsInTelemetry) {
        this.includeBindingsInTelemetry = includeBindingsInTelemetry;
        return this;
    }

    /**
     * Add a callback used when statement execution throws SQLException.
     * Latest registered callbacks are fired first.
     */
    @Beta
    public SqlStatements addExceptionHandler(SqlExceptionHandler handler) {
        exceptionHandlers.add(handler);
        return this;
    }

    /**
     * Returns cache statistics for the internal template cache. This returns a cache specific object,
     * so the user needs to know what caching library is in use.
     *
     * @param <T> the type of the cache statistics object
     */
    @Beta
    public <T> T cacheStats() {
        return templateCache.getStats();
    }


    void customize(Statement statement) throws SQLException {
        if (queryTimeout != null) {
            statement.setQueryTimeout(queryTimeout);
        }
    }

    @Override
    public SqlStatements createCopy() {
        return new SqlStatements(this);
    }

    Collection<StatementCustomizer> getCustomizers() {
        return customizers;
    }

    Collection<StatementContextListener> getContextListeners() {
        return contextListeners;
    }

    String preparedRender(String template, StatementContext ctx) {
        try {
            return Optional.ofNullable(
                            templateCache.getWithLoader(
                                    new StatementCacheKey(templateEngine, template),
                                    cacheLoaderFunction(ctx)))
                    .orElse(cx -> templateEngine.render(template, cx)) // fall-back to old behavior
                    .apply(ctx);
        } catch (final IllegalArgumentException e) {
            throw new UnableToCreateStatementException("Exception rendering SQL template", e, ctx);
        }
    }

    UnableToExecuteStatementException handleException(SQLException e, StatementContext ctx) {
        var handlerIter = exceptionHandlers.descendingIterator();
        while (handlerIter.hasNext()) {
            handlerIter.next().handle(e, ctx);
        }
        throw new UnableToExecuteStatementException(e, ctx);
    }

    private static JdbiCacheLoader<StatementCacheKey, Function<StatementContext, String>> cacheLoaderFunction(StatementContext ctx) {
        return key -> key.getTemplateEngine().parse(key.getTemplate(), ctx.getConfig()).orElse(null);
    }

    private static final class StatementCacheKey {

        private final TemplateEngine templateEngine;
        private final String template;

        StatementCacheKey(TemplateEngine templateEngine, String template) {
            this.templateEngine = templateEngine;
            this.template = template;
        }

        TemplateEngine getTemplateEngine() {
            return templateEngine;
        }

        String getTemplate() {
            return template;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (o == null || getClass() != o.getClass()) {
                return false;
            }
            StatementCacheKey that = (StatementCacheKey) o;
            return templateEngine.equals(that.templateEngine) && template.equals(that.template);
        }

        @Override
        public int hashCode() {
            return Objects.hash(templateEngine, template);
        }

        @Override
        public String toString() {
            return new StringJoiner(", ", StatementCacheKey.class.getSimpleName() + "[", "]")
                    .add("templateEngine=" + templateEngine)
                    .add("template='" + template + "'")
                    .toString();
        }
    }
}
