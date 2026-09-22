package kat.respect.b2.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public abstract class Command {
    private final String name;
    private final String description;
    private final String syntax;
    private final List<String> aliases;

    protected Command(String name, String description, String syntax, String... aliases) {
        this.name = name;
        this.description = description;
        this.syntax = syntax;
        this.aliases = aliases.length == 0 ? Collections.emptyList() : Arrays.asList(aliases);
    }

    public abstract void execute(String[] args);

    public List<String> complete(String[] args) {
        return Collections.emptyList();
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getSyntax() {
        return syntax;
    }

    public List<String> getAliases() {
        return aliases;
    }

    public boolean matches(String label) {
        if (name.equalsIgnoreCase(label)) return true;
        for (String alias : aliases) {
            if (alias.equalsIgnoreCase(label)) return true;
        }
        return false;
    }
}
