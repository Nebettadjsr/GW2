import json,collections
cat=json.load(open(r'C:/Users/Administrator/IdeaProjects/GW2/target/supervision/catalog-pilot/backend/src/main/resources/mystic-forge/catalog.json',encoding='utf-8'))
items=cat['items']
nm=lambda i: items.get(str(i),{}).get('name',str(i))
routes=collections.defaultdict(list)
for r in cat['recipes']:
    ings=[i for i,_ in r['ingredients']]
    if r['outputItemId'] not in ings: routes[r['outputItemId']].append(ings)
leaf=set(int(x) for x in open("depth-storage.txt") if x.strip())
def forge_ings(i,out):
    if i in leaf: return []
    return [rt for rt in routes.get(i,[]) if out not in rt]
res=collections.Counter(); ex=collections.defaultdict(list)
for r in cat['recipes']:
    out=r['outputItemId']
    nonleaf=[i for i,_ in r['ingredients'] if forge_ings(i,out)]
    if not nonleaf: k='COMPACT'
    elif len(nonleaf)==1 and any(all(not forge_ings(j,out) for j in rt) for rt in forge_ings(nonleaf[0],out)): k='COMPACT_WITH_STEP'
    else: k='FULL'
    res[k]+=1
    if len(ex[k])<6: ex[k].append(r['page']+' ['+', '.join(nm(i) for i in nonleaf)+']')
print(dict(res))
for k in ex: print(k, ex[k])
for p in ['Recipe: Satchel of Vigorous Student Armor (Master)#recipe1','Vital 9 Agony Infusion#recipe4','Endless Toy Soldier Tonic#recipe2','Antonina#recipe1',"Berserker's Aetherized Vermilion Staff#recipe1"]:
    r=next(x for x in cat['recipes'] if x['page']==p); out=r['outputItemId']
    print(p,[nm(i) for i,_ in r['ingredients'] if forge_ings(i,out)])
