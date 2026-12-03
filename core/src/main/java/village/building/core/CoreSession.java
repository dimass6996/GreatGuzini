package village.building.core;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

import static village.building.core.Construction.*;
import static village.building.core.CoreValidator.*;

/** Transaction boundary shared by interactive edits, imports and a future authoritative host. */
public final class CoreSession {
    public record Proposal(Blueprint candidate,Result report) {
        public boolean valid() { return report.valid(); }
    }

    private static final int HISTORY=48;
    private final CoreValidator validator;
    private final ArrayDeque<Blueprint> back=new ArrayDeque<>(), forward=new ArrayDeque<>();
    private Blueprint plan;
    private Result state;

    public CoreSession(CoreValidator validator,Blueprint initial) {
        this.validator=validator;
        state=validator.inspect(initial,false);
        state.requireValid();
        plan=initial;
    }

    public Blueprint plan() { return plan; }
    public Result state() { return state; }
    public Result ready() { return validator.inspect(plan,true); }

    public Proposal preview(Command command) {
        if(command.expectedRevision()!=plan.revision()) return failure("REVISION","", "The blueprint changed before this edit");
        var elements=new LinkedHashMap<>(plan.elements());
        for(String id:command.remove()) if(elements.remove(id)==null) return failure("UNKNOWN",id,"Component no longer exists");
        var changed=new HashSet<String>();
        for(Element e:command.put()) {
            if(!changed.add(e.id())) return failure("DUPLICATE",e.id(),"Duplicate edit for a component");
            var old=plan.elements().get(e.id());
            if(old!=null && old.getClass()!=e.getClass()) return failure("TYPE",e.id(),"Stable id cannot change type");
            elements.put(e.id(),e);
        }
        var paint=new LinkedHashMap<>(plan.paint());
        paint.entrySet().removeIf(e->!elements.containsKey(e.getValue().element()));
        for(Paint finish:command.paint()) paint.put(finish.key(),finish);
        var draft=new Blueprint(plan.id(),plan.revision()+1,plan.elevationMm(),elements,paint,
            command.graphics()==null?plan.graphics():command.graphics());
        return new Proposal(draft,validator.inspect(draft,false));
    }

    private Proposal failure(String code,String id,String message) {
        return new Proposal(plan,new Result(List.of(new Issue(code,id,"",message)),null));
    }

    public Proposal apply(Command command) {
        Proposal result=preview(command);
        if(!result.valid()) return result;
        push(back,plan);
        forward.clear();
        plan=result.candidate;
        state=result.report;
        return result;
    }

    public Result replace(Blueprint draft) {
        Blueprint next=atRevision(draft,plan.revision()+1);
        Result verified=validator.inspect(next,false);
        if(verified.valid()) {
            push(back,plan);forward.clear();plan=next;state=verified;
        }
        return verified;
    }

    public boolean undo() { return history(back,forward); }
    public boolean redo() { return history(forward,back); }

    private boolean history(ArrayDeque<Blueprint> from,ArrayDeque<Blueprint> to) {
        if(from.isEmpty()) return false;
        var next=atRevision(from.peek(),plan.revision()+1);
        Result verified=validator.inspect(next,false);
        if(!verified.valid()) return false;
        from.removeFirst(); push(to,plan); plan=next; state=verified;
        return true;
    }

    private static Blueprint atRevision(Blueprint b,long revision) {
        return new Blueprint(b.id(),revision,b.elevationMm(),b.elements(),b.paint(),b.graphics());
    }

    private static void push(ArrayDeque<Blueprint> pile,Blueprint b) {
        pile.addFirst(b);
        if(pile.size()>HISTORY) pile.removeLast();
    }
}
