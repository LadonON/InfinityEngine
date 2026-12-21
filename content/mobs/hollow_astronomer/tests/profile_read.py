"""Where the engine's tick spends its time. usage: profile_read.py <jfr print output>"""
import sys
from collections import Counter
ev=open(sys.argv[1],encoding='utf8',errors='replace').read().split("jdk.ExecutionSample {")[1:]
main=[e for e in ev if 'sampledThread = "Server thread"' in e]; ie=[e for e in main if "InfinityEngine.tickAll" in e]
print("samples",len(ev),"| server thread",len(main),"| in the engine's tick",len(ie))
leaf,own=Counter(),Counter()
for e in ie:
    f=[l.strip().split(" line:")[0] for l in e.split("stackTrace = [")[1].splitlines()[1:] if "(" in l]
    leaf[f[0][:100]]+=1
    for x in {g for g in f if "infinityengine" in g}: own[x[:130]]+=1
for n,c in own.most_common(22): print(c,n)
print("-- innermost"); [print(c,n) for n,c in leaf.most_common(8)]
