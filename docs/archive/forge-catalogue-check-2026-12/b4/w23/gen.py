import json,sys
out=[]
def rec(page,unit,rev,label,findings,issues,pv="ok",gaps=None,stat=None,nonforge=None,notes=""):
    out.append({"page":page,"kind":"new","unit":unit,"dataVerdict":"ok","pageVerdict":pv,"wikiRevision":rev,"proposedLabel":label,
      "findings":findings,"pageIssues":issues,"correctedEntries":[],"acquisitionGaps":gaps or [],"discontinued":None,
      "statVariants":stat,"nonForgeRoute":nonforge,"notes":notes})
D4m="D4 all leaves TP-tradeable (core/fragment, dust) or vendor (wine coin 25s4c Miyani; Mystic Binding Agent 10 Laurel; Mystic Crystal 3 Spirit Shard per catalogue)"
for name,core,rev,uid in [("Onyx Lodestone","Onyx Core",2894669,24310),("Molten Lodestone","Molten Core",2217127,24315)]:
    u=f"{name} [MATERIALS]"
    rec(f"{name}#recipe1",u,rev,f"Wine · 1 Bottle of Elonian Wine",
      ["D1 revision matches",f"D2 fixed 1 (no quantity on wiki)",f"D3 2 {core}, 1 Bottle of Elonian Wine, 1 Pile of Crystalline Dust, 1 Mystic Crystal - matches","D4 all TP-tradeable or vendor","D5 none","D6 none (also drops/map bonus reward, TP-tradeable; Forge result certain)"],
      ["P1 siblings differ only in Bottle of Elonian Wine vs Mystic Binding Agent; current labels tell it","P5 COMPACT fits (cores and dust are material storage)","P8 correct"])
    rec(f"{name}#recipe2",u,rev,f"Binding agent · 1 Mystic Binding Agent",
      ["D1 revision matches","D2 fixed 1",f"D3 2 {core}, 1 Mystic Binding Agent, 1 Pile of Crystalline Dust, 1 Mystic Crystal - matches","D4 Mystic Binding Agent laurel vendor in catalogue; rest TP/vendor","D5 none"],
      ["P1 see recipe1; label tells the difference","P5 COMPACT fits","P8 correct"])
for name,frag,rev in [("Crystal Shard","Crystal Fragment",2904760),("Molten Shard","Molten Fragment",2217134)]:
    u=f"{name} [MATERIALS]"
    rec(f"{name}#recipe1",u,rev,f"1 per forge · 2 {frag} + Bottle of Elonian Wine",
      ["D1 revision matches","D2 fixed 1",f"D3 2 {frag}, 1 Bottle of Elonian Wine, 1 Pile of Luminous Dust, 1 Mystic Crystal - matches","D4 all TP-tradeable or vendor","D5 none","D6 none"],
      ["P1 siblings differ in fragment count, wine vs binding agent and output 1 vs 3; current labels show the ingredient difference, the output count is shown on the page","P5 COMPACT fits","P8 correct"])
    rec(f"{name}#recipe2",u,rev,f"3 per forge · 6 {frag} + Mystic Binding Agent",
      ["D1 revision matches","D2 fixed 3 (wiki quantity = 3)",f"D3 6 {frag}, 1 Mystic Binding Agent, 1 Pile of Luminous Dust, 1 Mystic Crystal - matches","D4 all TP-tradeable or vendor","D5 none"],
      ["P1 see recipe1","P5 COMPACT fits","P8 correct"])
rec("Bolt of Linen#recipe2","Bolt of Linen [MATERIALS]",2631350,"Promotion · 250 Bolt of Cotton",
  ["D1 revision matches","D2 range 40-190 (wiki quantity=40, upper quantity=190), mean 86.34 (WIKI)","D3 250 Bolt of Cotton, 1 Bolt of Linen, 5 Pile of Radiant Dust, 6 Philosopher's Stone - matches","D4 all TP-tradeable or vendor (Philosopher's Stone: Spirit Shard vendor)","D5 none"],
  ["P1 no siblings","P3/P7 skipped (EXPECTED rule)","P5 COMPACT fits","P8 correct: range promotion"],
  nonforge="Refinement from 2 Linen Scrap (armorsmith, leatherworker, scribe, tailor 225); certain route, Forge is a range promotion")
rec("Large Scale#recipe1","Large Scale [MATERIALS]",2659085,"Promotion · 50 Smooth Scale",
  ["D1 revision matches","D2 range 6-40 (wiki quantity=6, upper quantity=40), mean 18.51 (WIKI)","D3 50 Smooth Scale, 1 Large Scale, 5 Pile of Incandescent Dust, 4 Philosopher's Stone - matches","D4 all TP-tradeable or vendor","D5 none","D6 none"],
  ["P1 no siblings","P3/P7 skipped (EXPECTED rule)","P5 COMPACT fits","P8 correct"])
for out_name,base,attuned,rev,stat in [("Attuned Seal of the Khan-Ur (Infused)","Seal of the Khan-Ur (Infused)","Attuned Seal of the Khan-Ur",2809880,"fixed prefix (Rabid+Apothecary per wiki infobox), kept"),
                                   ("Attuned Black Ice Band (Infused)","Black Ice Band (Infused)","Attuned Black Ice Band",2809832,"selectable (all ascended trinket prefixes); stats kept"),
                                   ("Attuned Purge Signet (Infused)","Purge Signet (Infused)","Attuned Purge Signet",2809868,"fixed prefix (Apothecary per wiki infobox), kept")]:
    u=f"{out_name} [OTHER]"
    rec(f"{out_name}#recipe1",u,rev,f"From infused ring · 1 {base}",
      ["D1 revision matches","D2 fixed 1",f"D3 1 {base}, 1 Agonized Essence, 1 +1 Agony Infusion (wiki '1 1 Agony Infusion'), 1 Philosopher's Stone - matches","D4 {base} has its own Forge recipe; +1 Agony Infusion Fractal Relic vendor; Agonized Essence gap already known","D5 none","D6 none"],
      ["P1 siblings differ in the starting ring (infused vs attuned) and the matching ingredients; current labels 'From ...' tell it","P5 COMPACT_WITH_STEP fits (one Forge step: the infused ring)","P8 correct"],stat=stat)
    rec(f"{out_name}#recipe2",u,rev,f"From attuned ring · 1 {attuned}",
      ["D1 revision matches","D2 fixed 1",f"D3 1 {attuned}, 1 Shard of Crystallized Mists Essence, 3 Glob of Coagulated Mists Essence, 5 Vial of Condensed Mists Essence - matches","D4 mists essences are material storage (origin gap already known); attuned ring has its own Forge recipe","D5 none"],
      ["P1 see recipe1","P5 COMPACT_WITH_STEP fits (mists essences are material storage, only the attuned ring is a Forge step)","P8 correct"],stat=stat)
gl_gaps=[{"itemId":43772,"name":"Charged Quartz Crystal","wiki":"Recipe source=automatic, type=Place of power, timegate=y: 25 Quartz Crystal -> 1 (once a day); account bound. Catalogue has only an OTHER placeholder"},
         {"itemId":43773,"name":"Quartz Crystal","wiki":"TP-tradeable per API (no AccountBound); catalogue has only an OTHER placeholder"}]
for w,inp,oid,rev in [("heavy",88197,88140,2817189),("light",88122,88149,2817190),("medium",88207,88208,2817191)]:
    g=gl_gaps+[{"itemId":inp,"name":f"Lightning-Touched Zephyrite Gloves ({w})","wiki":"TP-tradeable per API (bound on use); catalogue OTHER placeholder links to the disambiguation page 'Lightning-Touched Zephyrite Gloves'"}]
    rec(f"Lightning-Blessed Zephyrite Gloves ({w})#recipe1","Lightning-Blessed Zephyrite Gloves [ARMOR]",rev,f"{w.capitalize()} · 1 Lightning-Touched Zephyrite Gloves ({w})",
      ["D1 revision matches","D2 fixed 1 (output id %d, class %s)"%(oid,w),f"D3 1 Lightning-Touched Zephyrite Gloves ({w}) id {inp}, 250 Quartz Crystal, 5 Charged Quartz Crystal, 20 Bottle of Elonian Wine - matches","D4 Charged Quartz Crystal: account bound, made at a Place of Power from 25 Quartz Crystal once a day; catalogue placeholder. Quartz Crystal and input gloves TP-tradeable with placeholders","D5 none","D6 none"],
      ["P1 siblings differ only in armor weight (output item and matching input gloves); labels are null so 'Recipe N -> 1 each' does not tell heavy/light/medium",
       "P3 wiki link opens the disambiguation page 'Lightning-Blessed Zephyrite Gloves', not this recipe; target should be 'Lightning-Blessed Zephyrite Gloves (%s)' (not the (level N) type)"%w,
       "P6 Charged Quartz Crystal is account bound with only a placeholder origin: page shows no price/'?' although the wiki gives 25 Quartz Crystal at a Place of Power (daily)",
       "P8 the ingredient tile reads 'Lightning-Touched Zephyrite Gloves' without weight, so a player cannot tell which of three TP items to buy",
       "P5 COMPACT fits under variant C (Charged Quartz Crystal is material storage)"],
      pv="issue",gaps=g,stat="selectable (all exotic prefixes)",notes="5 Charged Quartz Crystal = 125 Quartz Crystal and 5 days of time-gated charging")
json.dump(out,open(sys.argv[1],"w",encoding="utf-8"),ensure_ascii=False,indent=1)
print(len(out))
