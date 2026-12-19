package village.character;

import java.util.ArrayDeque;

/** Treats one slider gesture as one history entry. */
final class CreatorHistory {
    private final ArrayDeque<CharacterAppearance> past=new ArrayDeque<>(), future=new ArrayDeque<>();
    private CharacterAppearance value, start;

    CreatorHistory(CharacterAppearance initial) { value=initial; }
    CharacterAppearance value() { return value; }

    void begin() { if (start==null) start=value; }
    void preview(CharacterAppearance edit) { value=edit; }
    void commit() {
        if (start==null) return;
        if (!start.equals(value)) {
            past.addLast(start);
            if (past.size()>80) past.removeFirst();
            future.clear();
        }
        start=null;
    }

    void choose(CharacterAppearance edit) { begin(); preview(edit); commit(); }
    boolean canUndo() { return !past.isEmpty(); }
    boolean canRedo() { return !future.isEmpty(); }

    void undo() {
        commit();
        if (!canUndo()) return;
        future.addLast(value);
        value=past.removeLast();
    }

    void redo() {
        commit();
        if (!canRedo()) return;
        past.addLast(value);
        value=future.removeLast();
    }
}
