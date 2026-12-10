import json, collections, urllib.parse, sys
cat=json.load(open(r'C:/Users/Administrator/IdeaProjects/GW2/target/supervision/catalog-pilot/backend/src/main/resources/mystic-forge/catalog.json',encoding='utf-8'))
rows=json.load(open('local-recipes-2.json',encoding='utf-8'))['recipes']
items=cat['items']
out={}
# A duplicate ingredient sets
by=collections.defaultdict(list)
for r in cat['recipes']:
    key=tuple(sorted(tuple(x) if isinstance(x,list) else (x.get('itemId'),x.get('count')) for x in r.get('ingredients',[])))
    if key: by[key].append((r['page'],r.get('outputItemId')))
dup=[v for v in by.values() if len(v)>1]
out['A_same_ingredients_groups']=len(dup)
out['A_examples']=dup[:15]
# B path groups with >1 recipe and no label
grp=collections.defaultdict(list)
for r in rows: grp[(r['name'],r['category'])].append(r)
multi={k:v for k,v in grp.items() if len(v)>1}
out['B_groups_with_dropdown']=len(multi)
out['B_groups_all_unlabelled']=sum(1 for v in multi.values() if all(not x['pathLabel'] for x in v))
out['B_groups_distinct_outputs']=sum(1 for v in multi.values() if len({x['outputItemId'] for x in v})>1)
# C same name in several categories
cats=collections.defaultdict(set)
for r in rows: cats[r['name']].add(r['category'])
out['C_names_in_several_tiles']=sorted([n+': '+'/'.join(sorted(c)) for n,c in cats.items() if len(c)>1])
# D empty ingredient ids
emp=[r['sourcePage'] for r in rows if not r['ingredientIds']]
out['D_empty_ingredients']=len(emp); out['D_examples']=emp[:20]
# E wiki url mismatch
mm=[]
for r in rows:
    base=r['sourcePage'].split('#')[0].split('/')[0]
    url=urllib.parse.unquote(r['wikiUrl'] or '').rsplit('/wiki/',1)[-1].replace('_',' ')
    if base and url!=base: mm.append((r['sourcePage'],url))
out['E_wikiurl_mismatch']=len(mm); out['E_examples']=mm[:25]
# G output used as its own category/ingredient
self_=[r['sourcePage'] for r in rows if any(r['name'] in (c if isinstance(c,str) else json.dumps(c)) for c in r['categoryIngredients'])]
out['G_self_category']=self_[:20]; out['G_count']=len(self_)
# outcome x layout
out['outcome_layout']=collections.Counter(f"{r['outcome']}/{r['detailLayout']}" for r in rows).most_common()
json.dump(out,open('lint-out.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
for k,v in out.items():
    print(k, v if not isinstance(v,list) or len(v)<6 else (len(v), v[:6]))
