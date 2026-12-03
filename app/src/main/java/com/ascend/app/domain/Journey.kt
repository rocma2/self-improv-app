package com.ascend.app.domain

/** Where an objective's GO button takes you. */
enum class JourneyGo { CHECK_IN, SLEEP, RUN, GYM, READ, WEIGHT, QUESTS, STATUS, TRAIN, GATES, STATS }

data class JourneyStep(val id: String, val title: String, val hint: String, val go: JourneyGo, val check: (AppState) -> Boolean)

data class Chapter(val number: Int, val name: String, val steps: List<JourneyStep>)

/** Where you are on the path: the chapter, the step to do now, and how far into the chapter you are. */
data class JourneyPos(val chapter: Chapter, val step: JourneyStep, val doneInChapter: Int)

/**
 * The main path: a short chain of objectives, one at a time, like a game's main quest.
 * Each step is checked from your real logs, so it completes itself.
 */
object Journey {
    const val STEP_GOLD = 30
    const val CHAPTER_GOLD = 100

    val chapters = listOf(
        Chapter(1, "Awakening", listOf(
            JourneyStep("c1-checkin", "Claim your first check-in", "One tap. Come back every day for a bigger reward.", JourneyGo.CHECK_IN) { it.checkIns.isNotEmpty() },
            JourneyStep("c1-sleep", "Log last night's sleep", "Takes 5 seconds. Sleep is a skill too.", JourneyGo.SLEEP) { it.sleeps.isNotEmpty() },
            JourneyStep("c1-read", "Read for 10 minutes", "Any book. Log the minutes when you're done.", JourneyGo.READ) { s -> s.minutes.any { it.skill == Skill.READING } },
            JourneyStep("c1-quest", "Finish one daily quest", "Pick the easiest one on your list.", JourneyGo.QUESTS) { s -> s.questRecords.any { it.status == QuestStatus.DONE } },
        )),
        Chapter(2, "First hunt", listOf(
            JourneyStep("c2-run", "Go for a run", "Any distance counts. Log it after.", JourneyGo.RUN) { it.runs.isNotEmpty() },
            JourneyStep("c2-gym", "Do a strength session", "Your Train tab shows today's lifts.", JourneyGo.GYM) { it.gym.isNotEmpty() },
            JourneyStep("c2-weigh", "Weigh yourself", "Morning, after the bathroom. This tracks your road to 72 kg.", JourneyGo.WEIGHT) { it.weighIns.size >= 2 },
            JourneyStep("c2-perfect", "Clear every quest in one day", "All of today's list. You get a stat point and a box.", JourneyGo.QUESTS) { it.dailyRewardDays.isNotEmpty() },
        )),
        Chapter(3, "The gates open", listOf(
            JourneyStep("c3-points", "Spend a stat point", "Tap the gold button in your status window.", JourneyGo.STATUS) { it.allocated.isNotEmpty() },
            JourneyStep("c3-enter", "Enter a gate", "Gates tab: pick one of this week's 3 gates.", JourneyGo.GATES) { s -> s.gates.any { it.status != GateStatus.OPEN } },
            JourneyStep("c3-chest", "Open a training chest", "Earn 50% of this week's training points.", JourneyGo.TRAIN) { it.tpClaims.isNotEmpty() },
            JourneyStep("c3-streak", "3 good days in a row", "Finish most of your quests three days running.", JourneyGo.QUESTS) { it.momentum.best >= 3 },
        )),
        Chapter(4, "Rise", listOf(
            JourneyStep("c4-clear", "Clear a gate", "Hit a gate's target before Sunday.", JourneyGo.GATES) { s -> s.gates.any { it.status == GateStatus.CLEARED } },
            JourneyStep("c4-week", "7 check-ins", "Show up 7 days. They don't have to be in a row.", JourneyGo.CHECK_IN) { it.checkIns.size >= 7 },
            JourneyStep("c4-rank", "Reach rank D", "2,500 total XP. Keep doing your quests.", JourneyGo.QUESTS) { it.totalXp >= Leveling.xpForRank(1) },
        )),
        Chapter(5, "Job change", listOf(
            JourneyStep("c5-level", "Reach level 10", "The job change trial unlocks.", JourneyGo.QUESTS) { Leveling.level(it.totalXp) >= Rpg.JOB_LEVEL },
            JourneyStep("c5-trial", "Start the trial", "Gates tab, Job change panel.", JourneyGo.GATES) { it.jobTrialStart != null || it.job != null },
            JourneyStep("c5-job", "Choose your class", "7 good days, then pick Striker, Vanguard, Sage or Warden.", JourneyGo.GATES) { it.job != null },
        )),
    )

    private val allSteps = chapters.flatMap { c -> c.steps.map { c to it } }

    /** The first step not done yet, or null when the whole path is complete. */
    fun current(state: AppState): JourneyPos? {
        val (chapter, step) = allSteps.firstOrNull { it.second.id !in state.journeyDone } ?: return null
        return JourneyPos(chapter, step, chapter.steps.count { it.id in state.journeyDone })
    }

    /** Marks every step whose goal is met and pays its reward. Many at once are summed in one message. */
    fun advance(state: AppState, events: MutableList<GameEvent>): AppState {
        if (!state.onboarded) return state
        val newly = allSteps.filter { (_, st) -> st.id !in state.journeyDone && st.check(state) }
        if (newly.isEmpty()) return state
        var s = state.copy(journeyDone = state.journeyDone + newly.map { it.second.id })
        var gold = STEP_GOLD * newly.size
        val finished = chapters.filter { c -> c.steps.any { st -> st.id in newly.map { it.second.id } } && c.steps.all { it.id in s.journeyDone } }
        gold += CHAPTER_GOLD * finished.size
        s = s.copy(gold = s.gold + gold)
        repeat(finished.size) { s = Rpg.addItem(s, Item.MYSTERY_BOX) }
        if (newly.size <= 2) newly.forEach { events += GameEvent.Message("[SYSTEM] Objective complete: ${it.second.title}. +$STEP_GOLD gold.") }
        else events += GameEvent.Message("[SYSTEM] ${newly.size} objectives complete. +${STEP_GOLD * newly.size} gold.")
        finished.forEach { events += GameEvent.Message("[SYSTEM] Chapter ${it.number} complete: ${it.name}! +$CHAPTER_GOLD gold, 1 mystery box.") }
        return s
    }
}
