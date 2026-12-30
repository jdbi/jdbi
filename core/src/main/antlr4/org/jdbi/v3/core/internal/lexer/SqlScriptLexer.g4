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

lexer grammar SqlScriptLexer;

options { caseInsensitive = true; superClass = JdbiLexer; }

@members {
    private java.util.Map<Integer, Integer> nextDelimiter;

    @Override
    public void reset() {
        super.reset();
        nextDelimiter = null;
    }

    // PostgreSQL's scanner accepts every non-ASCII byte in an identifier.
    private static boolean tagCharacter(int c, boolean first) {
        return c >= 128 || c == '_' || c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z'
            || !first && c >= '0' && c <= '9';
    }

    // Link consecutive occurrences of each exact delimiter once, including candidates
    // that share a dollar sign. A closing delimiter has no identifier boundary rule.
    private void indexDelimiters() {
        nextDelimiter = new java.util.HashMap<>();
        java.util.Map<String, Integer> previous = new java.util.HashMap<>();
        int start = _tokenStartCharIndex;
        for (int i = _input.index(); i < _input.size(); i++) {
            int c = _input.LA(i - _input.index() + 1);
            if (c == '$') {
                if (start >= 0) {
                    String delimiter = _input.getText(org.antlr.v4.runtime.misc.Interval.of(start, i));
                    Integer last = previous.put(delimiter, start);
                    if (last != null) {
                        nextDelimiter.put(last, start);
                    }
                }
                start = i;
            } else if (start >= 0 && !tagCharacter(c, i == start + 1)) {
                start = -1;
            }
        }
    }

    // Committed action after the first '$'. Leave unmatched input to the usual rules.
    private void dollarQuote() {
        int before = _input.LA(-2);
        if (before == '$' || tagCharacter(before, false)) {
            setType(OTHER);
            return;
        }
        if (nextDelimiter == null) {
            indexDelimiters();
        }
        Integer closing = nextDelimiter.get(_tokenStartCharIndex);
        if (closing != null) {
            int length = 2;
            while (_input.LA(length - 1) != '$') {
                length++;
            }
            // The final '$' of an opener cannot also begin its closing delimiter.
            if (closing < _tokenStartCharIndex + length) {
                closing = nextDelimiter.get(closing);
            }
            if (closing != null) {
                while (_input.index() < closing + length) {
                    getInterpreter().consume(_input);
                }
                return;
            }
        }
        setType(OTHER);
    }
}

COMMENT
    : '--' ~('\r' | '\n')* |
      '//' ~('\r' | '\n')* |
      {_input.LA(2) != '>'}? '#' ~('\r' | '\n')* // Exception for Postgres #> and #>> JSON operators
     { skip(); }
    ;

MULTI_LINE_COMMENT
    : '/*' .*? '*/' { skip(); }
    ;

NEWLINES
    : NEWLINE+
    ;

fragment NEWLINE
    : ('\r' | '\n')
    ;

fragment WHITESPACE
    : (' ' | '\t' | NEWLINE)
    ;

// A backslash escapes the next character, as in a double-quoted MySQL string. As a result,
// a double-quoted identifier that ends in a backslash does not end at its closing quote.
QUOTED_TEXT
    :   ('\'' (ESCAPE_SEQUENCE | ~'\'')* '\'')
    |   '"' ('\\' . | '""' | ~('"' | '\\'))* '"'
    |   '`' ('``' | ~'`')* '`'
    ;

DOLLAR_QUOTED_TEXT
    : '$' { dollarQuote(); }
    ;

BLOCK_BEGIN
    : 'BEGIN' WHITESPACE+
    ;

BLOCK_END
    : 'END' WHITESPACE*
    ;

fragment ESCAPE_SEQUENCE
    :  '\\' '\''
    ;

SEMICOLON
    :  ';'
    ;

LITERAL
    :  ('A'..'Z'|' '|'\t'|'0'..'9'|
        ','|'*'|'.'|'@'|'_'|'!'|'='|'('|')'|'['|']')+
    ;

OTHER
    :  .
    ;
