# LiquidBounce AutoBlock port

All combat state and action orchestration live inside KillAura.java. No independent AutoBlock class or custom block animation is installed. The former FullAB and Grim FullAB config values migrate to LiquidBounce.

## Default flow

The port uses LiquidBounce 0.42.0's default core: Interact, SimulateVanillaUse enabled, StopUsingItem, PrioritizeBlocking enabled, Reblock 0, PauseOnUnblock 0, Chance 100%, and Blink 0. The zero-delay values are fixed rather than exposed as custom delay settings.

A due click releases an owned native block, attacks, and attempts reblock in the same call. No cross-tick release stage, 50ms lookahead, shield activation wait, or separate recovery tick remains. Unblock Mode None keeps item use active while attacking, matching the upstream option.

Interact follows the actual facing ray: entity interaction or block interaction, then item use, with vanilla main-hand/offhand ordering. Basic uses the item directly. Native prediction uses the correct sequence and temporary yaw/pitch, restored in finally.

## Real use state

Only native Success with the expected hand and actual BLOCK item-use state establishes ownership. PASS or an uncancelled use packet is not proof of blocking. An unrelated active item is not adopted. Ordinary attacks are not held up by PrioritizeBlocking when there is no block-capable hand.

Native BLOCK capability, enabled features, and cooldowns determine the hand. Assume Shield is off by default and is only a compatibility probe. Legacy swords still require compatible protocol/item behavior; a modern sword without BLOCK capability cannot be made to block by this scheduler alone. No custom visual state masks that limitation.

Slowdown starts with the active item's native USE_EFFECTS and passes through SlowEvent, so NoSlow can adjust movement while AutoBlock controls item use. Holding an AutoBlock use allows normal sprint input checks. Velocity Extra Attack uses the same release/attack/reuse sequence and consumes a queued attempt when the attack runs. Item comparison ignores durability DAMAGE only. Failed release/use is not acknowledged as success, and a cancelled attack still attempts recovery.

Offline scheduler traces are simulated I/O, not evidence of server-accepted hits, continuous damage reduction, or Grim bypass. The upstream default also contains an actual release/attack/reuse sequence.

## Attribution

The adapted control flow comes from LiquidBounce 0.42.0, Copyright (c) 2015-2026 CCBlueX, under GPL-3.0-or-later. META-INF/NOTICE-LiquidBounce.txt is packaged with the project GPL license. The output name remains LeaderNextGen-0.1.jar.

## Movement packet ordering

Combat runs in the player UpdateEvent at priority 1100, after rotation preparation at priority 999 and before player movement/input simulation. It does not send attacks, interactions, or item-use packets from Motion Post. Item-use prediction uses the prepared current-tick angles, restored after native use, and the following movement submission uses the same rotation normalization. This addresses the Post-sensitive phase placement; the supplied Grim source also has separate action-order checks, so offline timing checks are not proof of a server bypass.

Normal auto-block cleanup respects a manually held use key. Attack preparation still performs the configured unblock operation before the click.

## Velocity ExtraAttack coordination

Velocity Hypixel ExtraAttack owns KillAura attack scheduling while attempts are queued and for the entire tick in which the final attempt is processed. KillAura keeps target selection, rotation requests, and non-attack block maintenance; both its attack readiness check and final hit sender yield. Queue exhaustion resumes aura eligibility on the following Velocity update, avoiding a second aura attack on the final extra-attack tick. Disabling ExtraAttack, changing Velocity mode, disabling the module, and changing worlds clear pending ownership. The knockback buffering phase alone does not suppress aura attacks. Offline regression covers one through five attempts with AutoBlock Off and LiquidBounce, including the real readiness and hit guards.
