# DefenderLift 🛗

**Lifts for survival Minecraft that you build yourself. You stand in the cabin and walk around while it drives. No mods for players.**

![Open doors, the panel in the cabin, and the cabin on its way](docs/lift.png)

<sub>Pictures are drawn from the plugin's own models, not taken in the game.</sub>

**New here?** [Install it](#install), then follow [the guide](#the-guide).

## What it can do

- **2 to 10 floors**, up to 100 blocks high
- **A glass cabin** in which you stand, walk and look out
- **Doors that open by themselves**, and screens that show where the lift is
- **Names for the floors** on the panel
- **Needs electricity** from [DefenderPower](https://github.com/DefenderMC/DefenderPower), like a lamp

## Install

1. Install [DefenderPower](https://github.com/DefenderMC/DefenderPower). Without it all lifts stand still.
2. Download the jar from [Releases](https://github.com/DefenderMC/DefenderLift/releases) and put it into the `plugins` folder of your Paper server.
3. Set [DefenderPack](https://github.com/DefenderMC/DefenderPack) 2.0.0 or newer as the server's resource pack. [Here is how](https://github.com/DefenderMC/DefenderPack#how-to-install-it).
4. Restart.

## The guide

1. [Get the parts](#1-get-the-parts)
2. [Build a lift](#2-build-a-lift)
3. [Use it](#3-use-it)
4. [Change it or take it away](#4-change-it-or-take-it-away)
5. [It does not work?](#it-does-not-work)

### 1. Get the parts

**There is no recipe yet.** An admin gives the parts to the players: `/lift give motor`, and `/lift give door 5` for 5 floors.

### 2. Build a lift

![Build a shaft, put the motor on top, place a door on every floor](docs/how-lift.png)

1. Build a shaft with **3 x 3 blocks of air inside**. The walls are full blocks, like stone or glass. Glass panes, slabs and stairs do not count.
2. On every floor, leave a hole of **3 x 3 blocks** in the wall, with solid ground in front of it. The floors are at least 4 blocks apart.
3. Put the **Lift Motor** over the middle of the shaft.
4. Right-click the ground in each hole with a **Floor Door**.
5. Put a **House Box** of DefenderPower with power within 16 blocks of the motor.

With the second door the cabin comes by itself. If something is missing, the game says what and where.

![The Lift Motor on top of a shaft](docs/motor.png)

### 3. Use it

| What | How |
|---|---|
| Call the lift | Right-click the door |
| Drive | Right-click the black panel in the cabin and click a floor. You can choose several |
| Open the door again | Click the same floor on the panel |

![The door closed, and a lift without power](docs/door.png)

You can walk in the cabin, but not jump. Everybody may ride.

### 4. Change it or take it away

| What | How |
|---|---|
| Name a floor, or take one door away | Shift + right-click its door |
| Change the speed, or take the whole lift away | Right-click the motor. You get all parts back |

Only the player who placed the motor, their friends and admins can do that. The friends are the same as in DefenderTrain.

### It does not work?

| Problem | Answer |
|---|---|
| "No power" | It needs a House Box with power within 16 blocks of the motor. From inside, you can always open the door with the panel |
| The lift stops on the way | Something is in the shaft. It goes back and says why |
| The power goes out while I ride | The lift goes slowly to the nearest floor and opens |
| I am in the shaft | Click the door from inside |
| I see purple and black boxes | The resource pack is missing or too old |

## Commands

| Command | What it does |
|---|---|
| `/lift give <motor\|door> [1-64]` | The parts |
| `/lift test [height]` | A cabin without doors to try the ride. It is gone after a restart |
| `/lift up`, `/lift down` | Drives the test cabin |
| `/lift mode <stand\|hold>`, `/lift speed <1-8>` | How the test cabin drives |
| `/lift remove` | Takes the test cabin away |

Permission: `defenderlift.admin` (OPs have it).

## Build it yourself

You need Java 21 or newer and Maven.

```
mvn package
```

The jar is then `target/DefenderLift-1.0.0.jar`. The code of DefenderPower is not needed: the small part that both use is in `src/main/java/smp/defender/power/api`. It is not put into the jar.

## Good to know

- A player can have 3 lifts, and 5 can drive at once on the server.
- Animals wait outside, except dogs of [DefenderPets](https://github.com/DefenderMC/DefenderPets). Items on the floor do not ride.
- The doorways are held shut with barrier blocks, also when the server or the plugin is off.
- With a very bad connection the lift holds you on an invisible seat until it has arrived.
- The inner name `stalin:` is from the first version. Items that players already own depend on it, so it stays.

## About

Made by Defender_XD1 for our own SMP, with a lot of help from AI. Tested on Paper 26.3.

## Licence

[GPL-3.0](LICENSE)
