"""Optional read-only QA sample. Transfer only public work IDs and validated score fields to the disposable emulator."""
import http.client,json,math,time,sys
from pathlib import Path
sample=[
("movie",278,"The Shawshank Redemption",1994),("series",1396,"Breaking Bad",2008),
("movie",550,"Fight Club",1999),("series",1399,"Game of Thrones",2011),
("movie",27205,"Inception",2010),("series",66732,"Stranger Things",2016),
("movie",157336,"Interstellar",2014),("series",82856,"The Mandalorian",2019),
("movie",238,"The Godfather",1972),("series",63174,"Lucifer",2016),
("movie",155,"The Dark Knight",2008),("series",100088,"The Last of Us",2023)]
p=Path(sys.argv[1])
def run():
    req=[dict(kind=k,tmdbId=i,title=t,year=y,locale="ar") for k,i,t,y in sample]
    c=http.client.HTTPSConnection("api.blofyplayer.com",timeout=10)
    c.request("POST","/api/metadata/v1/resolve",json.dumps(dict(action="poster_batch",items=req)),
        {"Accept":"application/json","Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store"})
    res=c.getresponse()
    print("PUBLIC_SAMPLE_HTTP",res.status)
    if res.status!=200:return []
    data=json.loads(res.read(262144))
    assert data.get("status")=="ready" and len(data["items"])==len(req)
    out={}
    for n,(w,r) in enumerate(zip(req,data["items"])):
        if r.get("status")!="hit" or r.get("index")!=n or r.get("tmdbId")!=w["tmdbId"] or r.get("kind")!=w["kind"]:continue
        if r.get("ambiguous") or r.get("conflict") or r.get("year",w["year"])!=w["year"] or not (95<=r.get("confidence",100)<=100):continue
        if not 90000<=r.get("ttlMs",0)<=300000:continue
        ratings=r.get("ratings",{})
        clean={}
        for key in ("imdb","tmdb","trakt","rt_critics","rt_audience"):
            value=ratings.get(key)
            if type(value) in (int,float) and math.isfinite(value) and 0<=value<=(100 if key.startswith("rt_") else 10):
                clean[key]=value
        if not all(k in clean for k in ("trakt","rt_critics","rt_audience")):continue
        kind=w["kind"]
        if kind not in out or len(clean)>len(out[kind]["ratings"]):
            out[kind]={**w,"status":"hit","ttlMs":r["ttlMs"],"ratings":clean,"seen":int(time.time()*1000)}
    return list(out.values())
try:
    result=run()
except Exception as e:
    print('PUBLIC_SAMPLE_UNAVAILABLE',type(e).__name__)
    result=[]
print('PUBLIC_SAMPLE_R17',[(r["kind"],len(r["ratings"])) for r in result])
p.write_text(json.dumps(result))
