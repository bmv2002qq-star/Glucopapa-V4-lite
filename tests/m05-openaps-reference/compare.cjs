'use strict';
const assert=require('node:assert/strict');
const {readFileSync}=require('node:fs');
const upstream=require(process.argv[2]);
const now=Date.parse('2000-01-01T00:00:00Z');
const rows=readFileSync(process.argv[3],'utf8').trim().split('\n').slice(1);
assert.equal(rows.length,279);
let whole=0, fractional=0, divergences=0, singular=0, maxWhole=0;
for(const row of rows){
  const [kind,...rest]=row.split(',');
  const [duration,peak,age,oldRemaining,oldActivity]=rest.map(Number);
  assert.ok([duration,peak,age,oldRemaining,oldActivity].every(Number.isFinite));
  const out=upstream({insulin:1,date:now-age*60000},now,'exponential',duration/60,peak,
    {curve:'rapid-acting',useCustomPeakTime:true,insulinPeakTime:peak});
  if(kind==='singularity'){
    assert.equal(Number.isFinite(out.iobContrib),false);
    assert.ok(oldRemaining>=0&&oldRemaining<=1);singular++;continue;
  }
  assert.ok(Number.isFinite(out.iobContrib)&&Number.isFinite(out.activityContrib));
  const err=Math.max(Math.abs(oldRemaining-out.iobContrib),Math.abs(oldActivity-out.activityContrib));
  if(kind==='whole'){
    assert.ok(err<1e-12);maxWhole=Math.max(maxWhole,err);whole++;
  }else if(kind==='fractional'){
    if(err>=1e-12)divergences++;fractional++;
  }else throw Error('Unknown fixture type');
}
assert.equal(whole,144);assert.equal(fractional,132);assert.equal(singular,3);assert.ok(divergences>0);
console.log(`PASS pinned OpenAPS: ${whole} whole-minute checks matched (max ${maxWhole.toExponential(3)}); ${divergences}/${fractional} sub-minute cases diverged; ${singular} upstream non-finite edge cases reproduced`);
