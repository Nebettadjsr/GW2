import json,sys
out=[]
def R(page,unit,rev,data,pagev,label,findings,issues,gaps=None,disc=None,nfr=None,notes="",stat=None,corr=None):
    out.append(dict(page=page,kind="new",unit=unit,dataVerdict=data,pageVerdict=pagev,wikiRevision=rev,proposedLabel=label,
      findings=findings,pageIssues=issues,correctedEntries=corr or [],acquisitionGaps=gaps or [],discontinued=disc,statVariants=stat,nonForgeRoute=nfr,notes=notes))
KIT="Salvage kit page: sold by general/crafting merchants and karma vendors for %s; account bound. Catalogue acquisition is an OTHER placeholder."
ToT={"itemId":36038,"name":"Trick-or-Treat Bag","wiki":"TP-tradeable (API flags NoSalvage, BulkConsume); Halloween drops/rewards. Catalogue acquisition is an OTHER placeholder (price via TP is fine)."}
# Compass
U="Attuned Marriner's Compass (Infused) [OTHER]"; rev=2713816
disc="Trinket infobox: '| status = discontinued' (known: marker not shown)"
R("Attuned Marriner's Compass (Infused)#recipe1",U,rev,"ok","issue","Infused ring · Marriner's Compass (Infused)",
 ["D1 revision matches","D2 fixed 1 (wiki recipe has no quantity; prefix selectable, stats kept/selectable)","D3 1 Marriner's Compass (Infused), 1 Agonized Essence, 1 +1 Agony Infusion, 1 Philosopher's Stone - matches","D4 Agonized Essence origin gap is known; +1 Agony Infusion Fractal Reliquary 25 Fractal Relic; Philosopher's Stone Miyani","D5 discontinued (see field)","D6 none"],
 ["P1 dropdown: siblings differ in the base ring (Infused vs Attuned) and the add-on set; current labels 'From ...' tell that - ok",
  "P5 served COMPACT, but Marriner's Compass (Infused) is itself a Forge product (Marriner's Compass#recipe1 via Mists essences) -> variant C should be COMPACT_WITH_STEP. The twin Attuned Band of the Brotherhood (Infused)#recipe1 has the same structure and IS served COMPACT_WITH_STEP; inconsistency likely because the intermediate 'Marriner's Compass (Infused)#recipe1' is marked UNKNOWN_QUANTITY (known (Infused) issue) and then treated as a leaf",
  "P6 none beyond known Agonized Essence gap","P8 otherwise correct: one infused attuned ring out, certain"],
 disc=disc,nfr=None,notes="Layout symptom of the known (Infused) UNKNOWN_QUANTITY marking; check once that fix lands.")
R("Attuned Marriner's Compass (Infused)#recipe2",U,rev,"ok","ok","Attuned ring · Attuned Marriner's Compass",
 ["D1 revision matches","D2 fixed 1","D3 1 Attuned Marriner's Compass, 1 Shard of Crystallized Mists Essence, 3 Glob of Coagulated Mists Essence, 5 Vial of Condensed Mists Essence - matches","D4 Mists essences are Advanced Crafting Materials storage (account bound); origin gaps known","D5 discontinued (see field)","D6 none"],
 ["P1 see recipe1 - labels ok","P5 COMPACT_WITH_STEP fits (only Attuned Marriner's Compass is a Forge step; Mists essences are material storage)","P8 correct"],disc=disc)
# Nougat
U="Nougat Center [MATERIALS]"; rev=2417269
kits=[("recipe1",23038,"Crude Salvage Kit","32 copper or 28 karma",2,2,"COMPACT"),("recipe2",23040,"Basic Salvage Kit","88 copper or 77 karma",3,2,"COMPACT"),
 ("recipe3",95906,"Research Kit",None,7,5,"COMPACT"),("recipe4",23041,"Fine Salvage Kit","2 silver 88 copper or 252 karma",8,5,"COMPACT"),
 ("recipe5",23042,"Journeyman's Salvage Kit","8 silver or 2,800 karma",18,11,"COMPACT"),("recipe6",23043,"Master's Salvage Kit","15 silver 36 copper or 5,600 karma",45,26,"COMPACT"),
 ("recipe7",23045,"Mystic Salvage Kit",None,45,26,"COMPACT_WITH_STEP")]
for rid,kid,kn,price,q,n,lay in kits:
    gaps=[ToT]
    if price: gaps.insert(0,{"itemId":kid,"name":kn,"wiki":KIT%price})
    p5="P5 COMPACT_WITH_STEP fits (Mystic Salvage Kit is a Forge product; Plastic Fangs/Chattering Skull are Festive Materials storage)" if lay!="COMPACT" else "P5 COMPACT fits (Plastic Fangs/Chattering Skull are Festive Materials storage = basic)"
    R("Nougat Center#"+rid,U,rev,"ok","ok","x%d · %s"%(q,kn),
     ["D1 revision matches","D2 wiki 'quantity = %d'; amount kind for kits is the known Halloween salvage-kit item, not re-reported"%q,
      "D3 1 %s, 1 Trick-or-Treat Bag, %d Plastic Fangs, %d Chattering Skull - matches (wiki: 'Each of the recipes requires a full-charged kit')"%(kn,n,n),
      "D4 %s; Trick-or-Treat Bag TP-tradeable; Plastic Fangs/Chattering Skull TP-tradeable"%("Research Kit vendor Archaeologist 2 silver (in catalogue)" if kid==95906 else ("Mystic Salvage Kit has a Forge recipe" if kid==23045 else kn+" coin/karma vendor, catalogue placeholder")),
      "D5 none","D6 also drops from Halloween enemies; output is fixed item, no concern"],
     ["P1 7 siblings differ only in the salvage kit and the Fang/Skull count (and output amount); current labels name kit and counts - player can tell. Recipe7 lists Skull before Fangs (wiki order) unlike the other six - cosmetic, solved by proposed labels",p5,"P6 kit price '?' covered by the origin sweep","P8 correct apart from the known kit-amount question"],gaps=gaps)
# Venom Sac
R("Venom Sac#recipe1","Venom Sac [MATERIALS]",2968985,"ok","ok",None,
 ["D1 revision matches","D2 range 7-40 (wiki quantity/upper quantity), mean 18.51 (WIKI)","D3 50 Small Venom Sac, 1 Venom Sac, 5 Pile of Radiant Dust, 2 Philosopher's Stone - matches","D4 all material-storage TP items or Philosopher's Stone (Miyani)","D5 none","D6 drops/containers/map bonus; output item certain, no concern"],
 ["P1 no dropdown","P5 COMPACT fits (Small Venom Sac is material storage; Venom Sac input is a cycle)","P6 none","P8 correct: range with average"])
R("Iron Ingot#recipe2","Iron Ingot [MATERIALS]",3011298,"ok","ok",None,
 ["D1 revision matches","D2 range 40-200, mean 86.34 (WIKI)","D3 250 Bronze Ingot, 1 Iron Ingot, 5 Pile of Shimmering Dust, 2 Philosopher's Stone - matches","D4 Bronze Ingot crafted/TP; dust TP; Philosopher's Stone Miyani","D5 none","D6 refined from 3 Iron Ore by all crafters (rating 75); output item certain, no concern"],
 ["P1 no dropdown (recipe1 is not in the unit)","P5 COMPACT fits (Bronze Ingot is material storage / discipline refinement)","P6 none","P8 correct"],nfr="Refinement: 3 Iron Ore, all crafting disciplines at 75")
for U,base,rev,pairs in [("Charged Shard [MATERIALS]","Charged Shard",2378730,[("recipe1",1,"2 Charged Fragment, 1 Bottle of Elonian Wine, 1 Pile of Luminous Dust, 1 Mystic Crystal","Bottle of Elonian Wine"),("recipe2",3,"6 Charged Fragment, 1 Mystic Binding Agent, 1 Pile of Luminous Dust, 1 Mystic Crystal","Mystic Binding Agent")]),
                        ("Crystal Core [MATERIALS]","Crystal Core",2904756,[("recipe1",1,"2 Crystal Shard, 1 Bottle of Elonian Wine, 1 Pile of Incandescent Dust, 1 Mystic Crystal","Bottle of Elonian Wine"),("recipe2",2,"4 Crystal Shard, 1 Mystic Binding Agent, 1 Pile of Incandescent Dust, 1 Mystic Crystal","Mystic Binding Agent")])]:
    for rid,q,ing,dec in pairs:
        R(base+"#"+rid,U,rev,"ok","ok","x%d · %s"%(q,dec),
         ["D1 revision matches","D2 fixed %d"%q,"D3 "+ing+" - matches","D4 Elonian Wine Miyani coin; Mystic Crystal Miyani 3 Spirit Shard; Mystic Binding Agent Brass Nettlemoor 10 Laurel (account bound); fragments/shards and dust TP","D5 none","D6 gathered/dropped/map bonus; output fixed, no concern"],
         ["P1 2 siblings differ in Wine vs Binding Agent, the fragment count and the output amount; current label names both - ok","P5 COMPACT fits (all material storage or vendor)","P6 none","P8 correct"])
for U,base,rev,prec,disc_,gift in [("Flames of War [WEAPONS]","Flames of War",2800494,"Liturgy","Huntsman","Gift of Balthazar"),("Eureka [WEAPONS]","Eureka",2800492,"Endeavor","Weaponsmith","Gift of Eureka")]:
    for rid,m in [("recipe1","Maguuma"),("recipe2","Desert")]:
        R(base+"#"+rid,U,rev,"ok","ok","%s · Gift of %s Mastery"%(m,m),
         ["D1 revision matches","D2 fixed 1 (legendary, stats selectable - no stat pairs)","D3 1 %s, 1 %s, 1 Mystic Tribute, 1 Gift of %s Mastery - matches"%(prec,gift if base!="Eureka" else "Mystic Tribute"[:0]+"Gift of Eureka",m) if base!="Eureka" else "D3 1 Endeavor, 1 Mystic Tribute, 1 Gift of Eureka, 1 Gift of %s Mastery - matches"%m,
          "D4 %s precursor crafted by %s (CRAFTING acquisition present); gifts have Forge recipes"%(prec,disc_),"D5 none","D6 none (only Forge)"],
         ["P1 2 siblings differ only in Gift of Maguuma vs Desert Mastery (wiki: alternatives); label names the gift - ok","P5 FULL fits (Mystic Tribute, %s, Gift of %s Mastery are Forge steps; precursor = 'Craft with %s')"%(gift,m,disc_),"P6 none","P8 correct"])
U="Eternity [WEAPONS]"; rev=3178653
R("Eternity#recipe1",U,rev,"ok","ok","Weapons · Sunrise",
 ["D1 revision matches","D2 fixed 1","D3 1 Sunrise, 1 Twilight, 5 Pile of Crystalline Dust, 10 Philosopher's Stone - matches","D4 Sunrise/Twilight Forge; dust TP; Philosopher's Stone Miyani","D5 none","D6 none"],
 ["P1 2 siblings differ in Sunrise+Twilight vs Memory of Sunrise+Memory of Twilight; label tells - ok","P5 FULL fits (Sunrise and Twilight are Forge steps)","P6 none","P8 correct"])
R("Eternity#recipe2",U,rev,"ok","issue","Armory memories · Memory of Sunrise",
 ["D1 revision matches","D2 fixed 1; wiki note: 'An Eternity created from Memory of Sunrise and Memory of Twilight will be automatically bound to your Legendary Armory and can't be sold.'","D3 1 Memory of Sunrise, 1 Memory of Twilight, 5 Pile of Crystalline Dust, 10 Philosopher's Stone - matches","D4 Memories: account bound, OTHER placeholder; wiki origin = adding Sunrise/Twilight to the Legendary Armory","D5 none","D6 none"],
 ["P8 misleading: COMPACT page looks like 'throw 4 things in', but each Memory exists only after you have put Sunrise/Twilight in your Legendary Armory, and the Eternity made this way goes into the armory and cannot be sold - a value/profit shown for this path is not realisable; page should say 'needs Sunrise and Twilight in your Legendary Armory' and 'goes to armory, not sellable'",
  "P6 Memory of Sunrise/Twilight have no price or origin -> '?' (origin sweep), but the real cost is Sunrise/Twilight themselves",
  "P5 COMPACT technically matches variant C (memories are leaves), see P8"],
 gaps=[{"itemId":95081,"name":"Memory of Sunrise","wiki":"'Upon adding Sunrise to the Legendary Armory.' Account bound trophy (rev 3008323)."},{"itemId":95086,"name":"Memory of Twilight","wiki":"'Upon adding Twilight to the Legendary Armory.' Account bound (rev 3008324)."}])
U="Attuned Band of the Brotherhood (Infused) [OTHER]"; rev=2809828
R("Attuned Band of the Brotherhood (Infused)#recipe1",U,rev,"ok","ok","Infused ring · Band of the Brotherhood (Infused)",
 ["D1 revision matches","D2 fixed 1 (infobox prefix = captain, fixed stats)","D3 1 Band of the Brotherhood (Infused), 1 Agonized Essence, 1 +1 Agony Infusion, 1 Philosopher's Stone - matches","D4 Agonized Essence gap known; others vendor","D5 none","D6 none"],
 ["P1 siblings differ in base ring (Infused vs Attuned) and add-on set; 'From ...' labels tell it - ok","P5 COMPACT_WITH_STEP fits (Band of the Brotherhood (Infused) is one Forge step)","P8 correct"])
R("Attuned Band of the Brotherhood (Infused)#recipe2",U,rev,"ok","ok","Attuned ring · Attuned Band of the Brotherhood",
 ["D1 revision matches","D2 fixed 1","D3 1 Attuned Band of the Brotherhood, 1 Shard of Crystallized Mists Essence, 3 Glob of Coagulated Mists Essence, 5 Vial of Condensed Mists Essence - matches","D4 Mists essences material storage, gaps known","D5 none","D6 none"],
 ["P1 ok","P5 COMPACT_WITH_STEP fits","P8 correct"])
json.dump(out,open(sys.argv[1],'w',encoding='utf-8'),ensure_ascii=False,indent=1)
md=["# Chunk 27 result (10 units, %d recipes)"%len(out),"","| page | data | page | one-line reason |","|---|---|---|---|"]
for o in out:
    reason="matches wiki"
    if o['pageVerdict']=='issue': reason=[i for i in o['pageIssues'] if i.startswith(('P5 served','P8 mis'))][0][:150]
    elif o['acquisitionGaps']: reason="matches; origin gaps: "+", ".join(g['name'] for g in o['acquisitionGaps'])
    md.append("| %s | %s | %s | %s |"%(o['page'],o['dataVerdict'],o['pageVerdict'],reason.replace('|','/')))
md+=["","Requests: wiki 12 (10 unit pages + Memory of Sunrise + Memory of Twilight), 4 s apart; GW2 API 2 (items flags, materials storage).","","Hard: Attuned Marriner's Compass (Infused)#recipe1 layout differs from the identical Band recipe; traced to the known UNKNOWN_QUANTITY on the (Infused) intermediate. Salvage-kit vendor prices reused from earlier batch results."]
open(sys.argv[2],'w',encoding='utf-8').write("\n".join(md)+"\n")
print(len(out),sum(o['pageVerdict']=='issue' for o in out))
