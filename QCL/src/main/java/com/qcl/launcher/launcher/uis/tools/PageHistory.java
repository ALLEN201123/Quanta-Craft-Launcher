package com.qcl.launcher.launcher.uis.tools;
import java.util.List;

/** Reuse the existing page instance; A -> B -> A must not grow an unbounded stack. */
public final class PageHistory {
    private PageHistory() {}
    public static <T> void push(List<T> stack, T page, T home) {
        if (page == home) stack.clear();
        else for (int i=stack.size()-1;i>=0;i--) if (stack.get(i)==page) stack.remove(i);
        stack.add(page);
    }
    public static <T> T resume(List<T> stack,T home) {
        if (stack.isEmpty()) stack.add(home);
        return stack.get(stack.size()-1);
    }
}
