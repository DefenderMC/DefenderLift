package smp.defender.lift;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;

/** The windows with buttons. They are the game's own, so nobody needs a mod. Between opening one and clicking, everything can have changed, so every button looks again. */
class Menus {
    /** A button. It gets what was typed. */
    record Choice(String label, Consumer<String> job) {}
    final DefenderLift plugin;
    Menus(DefenderLift plugin) { this.plugin = plugin; }

    /** @param typed what is in the text field at the start, or null for no field */
    void open(Player p, String title, String text, String typed, List<Choice> choices) {
        List<ActionButton> buttons = choices.stream().map(c -> ActionButton.builder(Component.text(c.label)).width(150).action(DialogAction.customClick(
            (view, who) -> plugin.getServer().getScheduler().runTask(plugin, () -> { if (p.isOnline()) c.job.accept(typed == null ? "" : Objects.requireNonNullElse(view.getText("name"), "")); }),
            ClickCallback.Options.builder().uses(1).lifetime(java.time.Duration.ofMinutes(10)).build())).build()).toList();
        List<? extends DialogInput> inputs = typed == null ? List.of() : List.of(DialogInput.text("name", Component.text("Name")).initial(typed).maxLength(Lift.NAME).build());
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text(title)).canCloseWithEscape(true).body(List.of(DialogBody.plainMessage(Component.text(text), 300))).inputs(inputs).build())
            .type(DialogType.multiAction(buttons, ActionButton.builder(Component.text("Close")).build(), 2))));
    }
    static void say(Player p, String text, boolean good) { p.sendMessage(Component.text(text, good ? NamedTextColor.GOLD : NamedTextColor.RED)); }
    static String name(UUID who) { String n = Bukkit.getOfflinePlayer(who).getName(); return n == null ? "someone" : n; }

    /** The panel in the cabin. */
    void floors(Player p, Lift l) {
        List<Choice> all = new ArrayList<>();
        for (int y : l.doors.descendingKeySet()) {
            boolean here = l.stands() && y == l.here;
            all.add(new Choice(l.number(y) + ". " + l.name(y) + (here ? " (here)" : l.stops.has(y) ? " (pressed)" : ""), v -> {
                if (!plugin.lifts.all.contains(l)) return;
                if (!l.inside(p)) say(p, "You are not in the cabin any more", false); else l.press(p, y);
            }));
        }
        open(p, "Where to?", !l.powered() ? "The lift has no power. " + l.noPower() + "." : l.stands() ? "You are at " + l.name(l.here) + (l.isOpen() ? "." : ". Press this floor to open the door.") : "It stops at all pressed floors on the way.", null, all);
    }

    private boolean may(Player p, Lift l) {
        if (!plugin.lifts.all.contains(l)) return false;
        if (plugin.allowed(l.owner, p)) return true;
        say(p, "This lift belongs to " + name(l.owner) + ". Only they, their friends and admins can change it", false);
        return false;
    }
    private boolean near(Player p, Lift l) {
        Location o = p.getLocation();
        if (o.getWorld() == l.world && Math.abs(o.getX() - l.x - 0.5) <= 10 && Math.abs(o.getZ() - l.z - 0.5) <= 10 && o.getY() > l.low() - 8 && o.getY() < l.motorY + 8) return true;
        say(p, "You are too far away", false);
        return false;
    }

    /** Shift and right-click on a door. */
    void door(Player p, Lift l, Door d) {
        if (!may(p, l)) return;
        open(p, l.name(d.y), "Floor " + l.number(d.y) + " of " + l.doors.size() + ". The name is on the panel and on the screens.", l.name(d.y), List.of(
            new Choice("Save the name", v -> {
                if (!may(p, l) || l.doors.get(d.y) != d) return;
                String s = v.replaceAll("[\\p{Cntrl}§]", "").trim();
                if (s.length() > Lift.NAME) s = s.substring(0, Lift.NAME).trim();
                d.name = s.isEmpty() || s.equals("Floor " + l.number(d.y)) ? null : s;
                l.show();
                plugin.lifts.save();
                say(p, "This floor is called " + l.name(d.y), true);
            }),
            new Choice("Take this door down", v -> {
                if (!may(p, l) || l.doors.get(d.y) != d || !near(p, l) || !still(p, l)) return;
                plugin.lifts.take(l, d);
                Items.DOOR.give(p, 1);
                say(p, "The door is gone." + (l.ready ? "" : " The lift needs two doors"), true);
            })));
    }
    private boolean still(Player p, Lift l) {
        if (!l.stands()) { say(p, "Wait until the lift has stopped", false); return false; }
        if (!l.landThere()) { say(p, "Not all land of the lift is loaded. Come nearer", false); return false; }
        return true;
    }

    /** Right-click on the motor. */
    void motor(Player p, Lift l) {
        String wrong = l.problem();
        List<Choice> all = new ArrayList<>();
        if (plugin.allowed(l.owner, p)) {
            all.add(new Choice("Speed: " + l.speed() + " blocks a second", v -> { if (may(p, l)) { l.speed(l.speed() >= Lift.FASTEST ? Lift.SLOWEST : l.speed() + 1); plugin.lifts.save(); motor(p, l); } }));
            all.add(new Choice("Take the lift down", v -> {
                if (!may(p, l) || !near(p, l) || !still(p, l)) return;
                int n = l.doors.size();
                plugin.lifts.take(l);
                Items.MOTOR.give(p, 1);
                Items.DOOR.give(p, n);
                say(p, "The lift is gone. You have the motor and " + n + (n == 1 ? " door" : " doors"), true);
            }));
        }
        open(p, "Lift of " + name(l.owner), l.doors.size() + (l.doors.size() == 1 ? " floor. " : " floors. ") + (l.powered() ? "It has power. " : "No power: " + l.noPower() + ". ") + (wrong == null ? l.powered() ? "Everything is fine." : "Everything else is fine." : wrong + "."), null, all.isEmpty() ? List.of(new Choice("OK", v -> {})) : all);
    }
}
