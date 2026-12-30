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
package org.jdbi.v3.core.internal.lexer;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.misc.Interval;

/**
 * Base class of every generated lexer. A lexer grammar must set {@code superClass = JdbiLexer}.
 * <p>
 * ANTLR caches intervals in a static array without safe publication. On a CPU with a weak memory model, such as ARM,
 * another thread can read a cached interval before its bounds are visible, and a token then has the wrong text.
 * The static initializer fills the cache, so class initialization publishes it to every thread that creates a lexer.
 * <p>
 * Remove this class after an upgrade to an ANTLR release without the cache. {@code INTERVAL_POOL_MAX_VALUE} does not
 * exist in such a release.
 *
 * @see <a href="https://github.com/antlr/antlr4/issues/4901">antlr/antlr4#4901</a>
 */
abstract class JdbiLexer extends Lexer {
    static {
        for (int i = 0; i <= Interval.INTERVAL_POOL_MAX_VALUE; i++) {
            Interval.of(i, i);
        }
    }

    JdbiLexer(CharStream input) {
        super(input);
    }
}
