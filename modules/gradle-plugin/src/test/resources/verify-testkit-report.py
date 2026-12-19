import argparse
import datetime as dt
import json
import math
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
EXEC = 'schemaVersion reportType runId requestedTestId testId className tags backend selectedBackend declaredBackends declaredCapabilities backendCapabilities requestedBackend selectionReason unrunBackends startedAt durationMs status terminalState exitCode processExitCode processTermination environment fixture cleanupStatus summary result screenshots notes'
AGG = 'schemaVersion reportType runId requestedBackend startedAt durationMs status exitCode executionReports totalCount passedCount failedCount notRunCount failure'
STEP = 'id action status movementMode startedAt durationMs startTick endTick expected actual requestedPos serverReceivedPos actualPos failure'
FAILURE = 'phase code message expected actual stackTrace'
SHOT = 'stepId relativePath captureStatus capturedAt tick width height playerPosition playerRotation error'
REF = 'testId backend reportPath status exitCode processExitCode terminalState'
CAPS = {'WORLD_TICK','SERVER_INTERACTION','PLAYER_STATE','PLAYER_MOVEMENT','SAVE_LOADING','SERVER_READ','CLIENT_RENDERING','CLIENT_INPUT','CLIENT_SETTINGS','RESOURCE_RELOAD','SHADERS'}
BACKENDS = {'headless_client','windowed_client','gametest'}

def pairs(items):
    out = {}
    for key, value in items:
        assert key not in out, 'duplicate JSON key: ' + key
        out[key] = value
    return out

def load(path):
    value = json.loads(path.read_text(), object_pairs_hook=pairs,
                       parse_constant=lambda value: (_ for _ in ()).throw(AssertionError(value)))
    def strict(item):
        if isinstance(item,str): item.encode('utf-8',errors='strict')
        elif isinstance(item,float): assert math.isfinite(item), 'non-finite JSON number'
        elif isinstance(item,list):
            for child in item: strict(child)
        elif isinstance(item,dict):
            for key,child in item.items(): strict(key);strict(child)
    strict(value)
    return value

def keys(value, names):
    assert isinstance(value, dict), 'expected object'
    assert set(value) == set(names.split()), 'schema keys differ: ' + str(set(value) ^ set(names.split()))

def count(value):
    assert type(value) is int and value >= 0, 'expected nonnegative integer: ' + str(value)

def utc(value):
    if value is not None:
        assert isinstance(value, str)
        parsed = dt.datetime.fromisoformat(value.replace('Z', '+00:00'))
        assert parsed.utcoffset() == dt.timedelta(0), 'timestamp must be UTC'

def vector(value):
    if value is not None:
        keys(value, 'x y z')
        assert all(type(v) in (int, float) and math.isfinite(v) for v in value.values())

def failure(value):
    if value is not None:
        keys(value, FAILURE)
        assert value['phase'] in {'preflight','backend_selection','fixture_preflight','launch','world_ready','prepare','execute','step','cleanup','shutdown','process_exit','report_validation'}
        assert isinstance(value['code'], str) and isinstance(value['message'], str)
        assert value['stackTrace'] is None or isinstance(value['stackTrace'], str)

def execution(path, require_screenshot):
    value = load(path)
    keys(value, EXEC)
    assert value['schemaVersion'] == 1 and value['reportType'] == 'execution'
    assert all(isinstance(value[k], str) and value[k] for k in ['runId','requestedTestId','testId'])
    assert value['status'] in {'PASS','FAIL'} and value['exitCode'] == (0 if value['status']=='PASS' else 1)
    assert value['backend'] is None or value['backend'] in BACKENDS
    assert value['selectedBackend'] is None or value['selectedBackend'] in BACKENDS
    assert value['requestedBackend'] is None or value['requestedBackend'] in BACKENDS | {'all'}
    assert value['terminalState'] in {'completed','preflight_rejected','launch_failed','process_crashed','watchdog_terminated','report_validation_failed'}
    assert value['processTermination'] in {'not_started','normal_exit','nonzero_exit','abnormal','unknown'}
    for name in ['declaredBackends','unrunBackends']:
        assert isinstance(value[name], list) and len(value[name]) == len(set(value[name]))
        assert set(value[name]) <= BACKENDS
    for name in ['declaredCapabilities','backendCapabilities']:
        assert isinstance(value[name], list) and len(value[name]) == len(set(value[name]))
        assert set(value[name]) <= CAPS
    utc(value['startedAt']); count(value['durationMs'])
    keys(value['environment'], 'os arch javaVersion minecraftVersion neoforgeVersion mods packs')
    for group in ['mods','packs']:
        for item in value['environment'][group]:
            keys(item, 'id version sha256')
            assert isinstance(item['id'], str) and isinstance(item['version'], str)
    keys(value['fixture'], 'id sha256 copyRelativePath status')
    keys(value['summary'], 'stepCount passedSteps failedSteps timedOutSteps cancelledSteps firstFailedStepId consoleLogPath clientLogPath')
    keys(value['result'], 'steps failure')
    steps = value['result']['steps']
    for step in steps:
        keys(step, STEP)
        assert step['status'] in {'PASS','FAIL','TIMEOUT','CANCELLED'}
        assert step['movementMode'] in {'none','input','teleport'}
        count(step['durationMs']); utc(step['startedAt'])
        for name in ['requestedPos','serverReceivedPos','actualPos']: vector(step[name])
        failure(step['failure'])
    counters = {'stepCount':len(steps),'passedSteps':sum(s['status']=='PASS' for s in steps),
                'failedSteps':sum(s['status']=='FAIL' for s in steps),
                'timedOutSteps':sum(s['status']=='TIMEOUT' for s in steps),
                'cancelledSteps':sum(s['status']=='CANCELLED' for s in steps)}
    for name, expected in counters.items():
        count(value['summary'][name]); assert value['summary'][name] == expected, name
    failed_steps = [s for s in steps if s['status'] != 'PASS']
    assert value['summary']['firstFailedStepId'] == (failed_steps[0]['id'] if failed_steps else None)
    failure(value['result']['failure'])
    for note in value['notes']: keys(note, 'stepId code message omittedCoverage')
    assert len(value['screenshots']) <= 1, 'MVP evidence limit exceeded'
    successful_shots = 0
    for shot in value['screenshots']:
        keys(shot, SHOT); utc(shot['capturedAt']); vector(shot['playerPosition'])
        assert shot['captureStatus'] in {'success','failed','not_attempted'}
        if shot['playerRotation'] is not None: keys(shot['playerRotation'], 'yaw pitch')
        if shot['captureStatus'] == 'success':
            assert shot['relativePath']
            image = (path.parent / shot['relativePath']).resolve()
            assert image.is_relative_to(path.parent.resolve()) and image.is_file(), str(image)
            png = image.read_bytes()
            assert png[:8] == b'\x89PNG\r\n\x1a\n'
            assert struct.unpack('>II', png[16:24]) == (shot['width'],shot['height'])
            successful_shots += 1
    if require_screenshot: assert successful_shots == 1, 'successful evidence screenshot missing'
    if value['status'] == 'PASS':
        assert value['processExitCode'] == 0 and value['processTermination']=='normal_exit'
        assert value['cleanupStatus']=='completed' and value['result']['failure'] is None
        assert steps and not failed_steps
    else:
        assert value['result']['failure'] is not None or failed_steps
    return value


# Independent v2 contract: intentionally not imported/generated from Java or Gradle.
P2 = 'schemaVersion reportType runId requestedTestId testId className tags backend selectedBackend declaredCapabilities backendCapabilities startedAt durationMs status terminalState exitCode processExitCode processTermination environment fixture cleanupStatus summary result screenshots notes topologyRunId manifestDigest protocolVersion rosterDigest topology expectedParticipants participant reportOrigin process session'
T2 = 'schemaVersion reportType runId topologyRunId requestedTestId testId className tags requestedTopology requestedClientCount clientMode selectionReason manifestDigest protocolVersion rosterDigest expectedParticipants fixture startedAt durationMs status exitCode terminalState finalCommitId participantReports expectedCount passedCount failedCount missingCount notStartedCount failure'
A2 = 'schemaVersion reportType runId startedAt durationMs status exitCode totalCount passedCount failedCount notRunCount failure requestedTopology requestedClientCount clientMode topologyReports'
S2 = STEP + ' tickClock startServerEpoch endServerEpoch barrierId'
F2 = FAILURE + ' causeId participant originParticipant epoch barrierId missingParticipants'
B2 = 'id epoch status commitId commitServerTick localArriveTick localCommitTick durationMs missingParticipants'
R2 = 'participant backend schemaVersion reportPath status exitCode processExitCode terminalState reportOrigin'
TR2 = 'testId topologyRunId reportPath status exitCode terminalState'
TERMINALS2 = {'completed','preflight_rejected','launch_failed','process_crashed','watchdog_terminated','report_validation_failed','peer_aborted','session_failed'}
SERVER_CAPS2 = {'WORLD_TICK','SAVE_LOADING','SERVER_READ','SERVER_FIXTURE_CONTROL','NETWORK_BARRIER'}
CLIENT_CAPS2 = {'WORLD_TICK','PLAYER_STATE','CLIENT_RENDERING','CLIENT_INPUT','CLIENT_WORLD_READ','NETWORK_BARRIER'}

def labeled(label, fn, *args):
    try:
        return fn(*args)
    except (AssertionError, ValueError, KeyError, TypeError, OSError) as exc:
        detail=str(exc)
        if not detail:
            import linecache
            trace=exc.__traceback__
            while trace.tb_next is not None: trace=trace.tb_next
            detail='condition failed: '+linecache.getline(__file__,trace.tb_lineno).strip()
        raise AssertionError(label + ': ' + detail) from exc

def text2(value, nullable=False):
    assert (nullable and value is None) or (isinstance(value,str) and value.strip()), 'nonempty string required'

def integer2(value, nullable=False, minimum=0):
    assert (nullable and value is None) or (type(value) is int and value >= minimum), 'integer out of range: '+str(value)

def pid2(value, generation=False, uuid=False):
    keys(value, 'role index'+(' generation' if generation else '')+(' playerUuid' if uuid else ''))
    assert value['role'] in {'server','client'}
    integer2(value['index'])
    if value['role']=='server': assert value['index']==0
    if generation: assert type(value['generation']) is int and value['generation']==1
    if uuid:
        if value['role']=='server': assert value['playerUuid'] is None
        elif value['playerUuid'] is not None:
            import uuid as uuid_module
            uuid_module.UUID(value['playerUuid'])
    return {'role':value['role'],'index':value['index']}

def roster2(value, clients):
    integer2(clients, minimum=1)
    assert isinstance(value,list)
    for id in value: pid2(id)
    assert value == [{'role':'server','index':0}]+[{'role':'client','index':i} for i in range(clients)], 'expected fixed ordered roster'

def failure2(value):
    if value is None: return
    keys(value,F2)
    assert value['phase'] in {'preflight','backend_selection','fixture_preflight','launch','world_ready','prepare','execute','step','cleanup','shutdown','process_exit','report_validation','connect','session_ready','barrier','participant_lost'}
    for key in ['code','message','causeId']: text2(value[key])
    for key in ['participant','originParticipant']:
        if value[key] is not None: pid2(value[key])
    integer2(value['epoch'],True); text2(value['barrierId'],True)
    assert value['stackTrace'] is None or isinstance(value['stackTrace'],str)
    assert isinstance(value['missingParticipants'],list)
    for id in value['missingParticipants']: pid2(id)
    assert len(value['missingParticipants'])==len({(i['role'],i['index']) for i in value['missingParticipants']})

def outcome2(value):
    assert value['status'] in {'PASS','FAIL'}
    assert type(value['exitCode']) is int and value['exitCode']==(0 if value['status']=='PASS' else 1)

def fixture2(value):
    keys(value,'id sha256 copyRelativePath status')
    for field in ['id','sha256','copyRelativePath']:
        assert value[field] is None or isinstance(value[field],str)
    assert value['status'] in {'not_used','prepared','loaded','failed'}
    if value['status']=='not_used': assert value=={'id':None,'sha256':None,'copyRelativePath':None,'status':'not_used'}
    if value['copyRelativePath'] is not None:
        raw=Path(value['copyRelativePath'])
        assert not raw.is_absolute() and '\\' not in str(raw) and not any(p in {'..','.'} for p in raw.parts)

def step2(value):
    keys(value,S2)
    text2(value['id']);text2(value['action'])
    assert value['status'] in {'PASS','FAIL','TIMEOUT','CANCELLED'}
    assert value['movementMode'] in {'none','input','teleport'}
    assert value['tickClock'] in {'none','client','server'}
    if value['barrierId'] is not None: text2(value['barrierId']);assert value['tickClock']=='none'
    count(value['durationMs']);utc(value['startedAt'])
    for field in ['startTick','endTick','startServerEpoch','endServerEpoch']: integer2(value[field],True)
    for field in ['requestedPos','serverReceivedPos','actualPos']: vector(value[field])
    failure2(value['failure'])
    if value['status']=='PASS': assert value['failure'] is None

def participant2(path, candidate=False):
    p=labeled(str(path),load,path)
    keys(p,P2); assert type(p['schemaVersion']) is int and p['schemaVersion']==2 and p['reportType']=='participant'
    outcome2(p)
    for field in ['runId','topologyRunId','requestedTestId','testId','manifestDigest','protocolVersion']: text2(p[field])
    assert p['protocolVersion']=='testkit-mp/1'
    assert len(p['manifestDigest'])==64 and all(c in '0123456789abcdef' for c in p['manifestDigest'])
    assert p['className'] is None or isinstance(p['className'],str)
    assert isinstance(p['tags'],list) and len(p['tags'])==len(set(p['tags']))
    keys(p['topology'],'kind serverCount clientCount')
    assert p['topology']['kind']=='dedicated' and p['topology']['serverCount']==1
    roster2(p['expectedParticipants'],p['topology']['clientCount'])
    self_id=pid2(p['participant'],True,True);assert self_id in p['expectedParticipants']
    role=p['participant']['role']; allowed=SERVER_CAPS2 if role=='server' else CLIENT_CAPS2
    for field in ['declaredCapabilities','backendCapabilities']:
        assert isinstance(p[field],list) and len(p[field])==len(set(p[field])) and set(p[field])<=allowed
    assert set(p['backendCapabilities'])==allowed and set(p['declaredCapabilities'])<=set(p['backendCapabilities'])
    assert p['selectedBackend']==('dedicated_server' if role=='server' else p['selectedBackend'])
    assert p['selectedBackend'] in ({'dedicated_server'} if role=='server' else {'headless_client','windowed_client'})
    assert p['backend'] is None or p['backend']==p['selectedBackend']
    assert p['terminalState'] in TERMINALS2 and p['reportOrigin'] in {'game_host','launcher_synthetic'}
    assert p['processTermination'] in {'not_started','unknown','normal_exit','nonzero_exit','abnormal'}
    integer2(p['processExitCode'],True,-2147483648)
    if p['processExitCode'] is not None: assert p['processTermination']==('normal_exit' if p['processExitCode']==0 else 'nonzero_exit')
    keys(p['process'],'pid launcherExitCode lastPulseSeq lastTargetTick')
    for field in ['pid','lastPulseSeq','lastTargetTick']: integer2(p['process'][field],True)
    integer2(p['process']['launcherExitCode'],True,-2147483648)
    utc(p['startedAt']);count(p['durationMs'])
    keys(p['environment'],'os arch javaVersion minecraftVersion neoforgeVersion mods packs')
    for field in ['os','arch','javaVersion','minecraftVersion']:text2(p['environment'][field])
    text2(p['environment']['neoforgeVersion'],True)
    for field in ['mods','packs']:
        for mod in p['environment'][field]:keys(mod,'id version sha256');text2(mod['id']);text2(mod['version']);text2(mod['sha256'],True)
    fixture2(p['fixture'])
    if role=='client':assert p['fixture']=={'id':None,'sha256':None,'copyRelativePath':None,'status':'not_used'}
    assert p['cleanupStatus'] in {'not_started','completed','failed','incomplete'}
    keys(p['result'],'steps failure');steps=p['result']['steps'];assert isinstance(steps,list)
    for index,step in enumerate(steps): labeled('participant.result.steps['+str(index)+']',step2,step)
    assert len({s['id'] for s in steps})==len(steps), 'duplicate step id'
    labeled('participant.result.failure',failure2,p['result']['failure'])
    if p['result']['failure'] is not None:assert p['result']['failure']['participant']==self_id
    keys(p['summary'],'stepCount passedSteps failedSteps timedOutSteps cancelledSteps firstFailedStepId consoleLogPath clientLogPath')
    expected={'stepCount':len(steps),'passedSteps':sum(s['status']=='PASS' for s in steps),'failedSteps':sum(s['status']=='FAIL' for s in steps),'timedOutSteps':sum(s['status']=='TIMEOUT' for s in steps),'cancelledSteps':sum(s['status']=='CANCELLED' for s in steps)}
    for field,num in expected.items():count(p['summary'][field]);assert p['summary'][field]==num, 'participant.summary.'+field
    assert p['summary']['firstFailedStepId']==next((s['id'] for s in steps if s['status']!='PASS'),None)
    keys(p['session'],'completedEpochs finalCommitId barriers');traces=p['session']['barriers']
    for trace in traces:
        keys(trace,B2);text2(trace['id']);integer2(trace['epoch']);assert trace['status'] in {'PASS','FAIL','TIMEOUT','CANCELLED'}
        for field in ['commitServerTick','localArriveTick','localCommitTick']:integer2(trace[field],True)
        text2(trace['commitId'],True);count(trace['durationMs'])
        for id in trace['missingParticipants']:pid2(id)
        if trace['status']=='PASS':assert trace['commitId'] and all(trace[f] is not None for f in ['commitServerTick','localArriveTick','localCommitTick'])
    assert len({t['epoch'] for t in traces})==len(traces)
    integer2(p['session']['completedEpochs']);assert p['session']['completedEpochs']==sum(t['status']=='PASS' for t in traces)
    text2(p['session']['finalCommitId'],True)
    for shot in p['screenshots']:
        keys(shot,SHOT);utc(shot['capturedAt']);vector(shot['playerPosition'])
        assert shot['captureStatus'] in {'success','failed','not_attempted'}
        if shot['playerRotation'] is not None:keys(shot['playerRotation'],'yaw pitch')
        if shot['captureStatus']=='success':
            image=(path.parent/shot['relativePath']).resolve();assert image.is_relative_to(path.parent.resolve()) and image.is_file()
            data=image.read_bytes();assert data[:8]==b'\x89PNG\r\n\x1a\n' and struct.unpack('>II',data[16:24])==(shot['width'],shot['height'])
    for note in p['notes']:keys(note,'stepId code message omittedCoverage')
    if p['processTermination']=='not_started':assert p['process']['pid'] is None and p['processExitCode'] is None and p['backend'] is None and p['startedAt'] is None and p['cleanupStatus']=='not_started'
    if p['status']=='PASS':
        assert p['terminalState']=='completed' and p['reportOrigin']=='game_host' and p['cleanupStatus']=='completed' and p['result']['failure'] is None
        assert steps and all(s['status']=='PASS' for s in steps) and traces and all(t['status']=='PASS' for t in traces)
        assert [t['epoch'] for t in traces]==list(range(len(traces))) and [s['barrierId'] for s in steps if s['barrierId'] is not None]==[t['id'] for t in traces]
        assert p['session']['finalCommitId'] and p['rosterDigest'] and p['backend']==p['selectedBackend']
        if role=='client':assert p['participant']['playerUuid']
        else:assert p['fixture']['status']=='loaded' and all(p['fixture'][f] for f in ['id','sha256','copyRelativePath'])
        if not candidate:assert p['processExitCode']==0 and p['processTermination']=='normal_exit', 'participant.PASS requires actual game JVM exit 0'
    else:assert p['result']['failure'] is not None or any(s['status']!='PASS' for s in steps)
    if not candidate and p['terminalState']=='report_validation_failed':assert (path.parent/'report.invalid.json').exists(), 'invalid original not retained'
    if not candidate and p['terminalState']=='process_crashed' and p['reportOrigin']=='game_host':
        prior=labeled('participant.pre-crash',participant2,path.parent/'report.pre-crash.json',True);assert prior['status']=='PASS' and p['status']=='FAIL'
    return p

def resolve2(reference, base):
    raw=Path(reference);path=raw if raw.is_absolute() else ROOT/raw
    if not path.exists():path=base/raw
    assert path.is_file(), 'missing referenced report '+str(path)
    return path

def topology2(path):
    t=load(path);keys(t,T2);assert type(t['schemaVersion']) is int and t['schemaVersion']==2 and t['reportType']=='topology';outcome2(t)
    assert t['requestedTopology']=='dedicated' and t['clientMode'] in {'headless_client','windowed_client'}
    assert t['selectionReason'] in {'declared_topology','runtime_topology_override'};integer2(t['requestedClientCount'],True,1)
    for field in ['runId','topologyRunId','requestedTestId','testId','manifestDigest','protocolVersion']:text2(t[field])
    assert t['protocolVersion']=='testkit-mp/1';utc(t['startedAt']);count(t['durationMs']);fixture2(t['fixture']);failure2(t['failure']);assert t['terminalState'] in TERMINALS2
    roster2(t['expectedParticipants'],len(t['expectedParticipants'])-1)
    reports=[];paths=set()
    for index,ref in enumerate(t['participantReports']):
        keys(ref,R2);assert type(ref['schemaVersion']) is int and ref['schemaVersion']==2;pid2(ref['participant'],True);outcome2(ref)
        child=resolve2(ref['reportPath'],path.parent);assert child.resolve() not in paths;paths.add(child.resolve())
        p=labeled('topology.participantReports['+str(index)+'] '+str(child),participant2,child)
        assert {k:p['participant'][k] for k in ['role','index','generation']}==ref['participant']
        assert pid2(p['participant'],True,True)==t['expectedParticipants'][index]
        for field in ['backend','status','exitCode','processExitCode','terminalState','reportOrigin']:assert ref[field]==p[field], 'reference '+field
        for field in ['runId','topologyRunId','requestedTestId','testId','className','tags','manifestDigest','protocolVersion','expectedParticipants']:assert t[field]==p[field], 'topology identity '+field
        reports.append(p)
    assert len(reports)==len(t['expectedParticipants'])
    expected={'expectedCount':len(reports),'passedCount':sum(p['status']=='PASS' for p in reports),'failedCount':sum(p['status']=='FAIL' for p in reports),'missingCount':sum(p['reportOrigin']=='launcher_synthetic' for p in reports),'notStartedCount':sum(p['processTermination']=='not_started' for p in reports)}
    for field,num in expected.items():integer2(t[field]);assert t[field]==num, 'topology.'+field
    uuids=[p['participant']['playerUuid'] for p in reports if p['participant']['playerUuid'] is not None];assert len(uuids)==len(set(uuids))
    for p in reports:
        if p['status']=='PASS':assert p['session']['finalCommitId']==t['finalCommitId'] and p['rosterDigest']==t['rosterDigest']
    passed=all(p['status']=='PASS' for p in reports) and expected['missingCount']==0 and expected['notStartedCount']==0 and t['failure'] is None
    assert (t['status']=='PASS')==passed, 'topology.status differs from all-original-participants result'
    if passed:
        assert t['terminalState']=='completed' and t['finalCommitId'] and t['rosterDigest']
        import hashlib
        canonical='\n'.join(str(p['participant']['role'])+':'+str(p['participant']['index'])+'='+(p['participant']['playerUuid'] or '-') for p in reports)
        assert hashlib.sha256(canonical.encode()).hexdigest()==t['rosterDigest'], 'topology.rosterDigest does not match UUID bindings'
        for p in reports[1:]:assert [(b['id'],b['epoch'],b['commitId'],b['commitServerTick']) for b in p['session']['barriers']]==[(b['id'],b['epoch'],b['commitId'],b['commitServerTick']) for b in reports[0]['session']['barriers']], 'topology barrier commits differ'
    elif t['failure'] is not None and t['failure']['originParticipant'] is not None:
        assert t['failure']['originParticipant'] in t['expectedParticipants']
    return t

def aggregate2(path, expected_status):
    a=load(path);keys(a,A2);assert type(a['schemaVersion']) is int and a['schemaVersion']==2 and a['reportType']=='aggregate';outcome2(a)
    assert a['status']==expected_status, 'aggregate.status expected='+expected_status+' actual='+a['status']
    utc(a['startedAt']);count(a['durationMs']);failure2(a['failure'])
    assert a['requestedTopology']=='dedicated' and a['clientMode'] in {'headless_client','windowed_client'};integer2(a['requestedClientCount'],True,1)
    tops=[];seen=set()
    for index,ref in enumerate(a['topologyReports']):
        keys(ref,TR2);outcome2(ref)
        child=resolve2(ref['reportPath'],path.parent);assert child.resolve() not in seen;seen.add(child.resolve())
        top=labeled('aggregate.topologyReports['+str(index)+'] '+str(child),topology2,child)
        for field in ['testId','topologyRunId','status','exitCode','terminalState']:assert ref[field]==top[field], 'aggregate reference '+field
        assert a['runId']==top['runId'];tops.append(top)
    counts={'totalCount':len(tops),'passedCount':sum(t['status']=='PASS' for t in tops),'failedCount':sum(t['status']=='FAIL' for t in tops),'notRunCount':sum(t['notStartedCount']==t['expectedCount'] for t in tops)}
    for field,num in counts.items():integer2(a[field]);assert a[field]==num, 'aggregate.'+field
    passed=bool(tops) and all(t['status']=='PASS' for t in tops) and a['failure'] is None
    assert (a['status']=='PASS')==passed
    if not tops:assert a['failure'] is not None and a['status']=='FAIL'
    return {'valid':True,'schemaVersion':2,'status':a['status'],'runId':a['runId'],**counts,'topologies':[{'testId':t['testId'],'status':t['status'],'missingCount':t['missingCount'],'originParticipant':None if t['failure'] is None else t['failure']['originParticipant']} for t in tops]}

def main():
    global ROOT
    parser = argparse.ArgumentParser()
    parser.add_argument('summary', type=Path)
    parser.add_argument('--status', choices=['PASS','FAIL'], required=True)
    parser.add_argument('--root', type=Path, default=ROOT)
    parser.add_argument('--schema', type=int, choices=[1,2])
    parser.add_argument('--screenshot', action='store_true')
    parser.add_argument('--failure-expected')
    parser.add_argument('--failure-actual')
    args = parser.parse_args()
    ROOT = args.root.resolve()
    summary = labeled('aggregate '+str(args.summary),load,args.summary)
    assert type(summary.get('schemaVersion')) is int and summary['schemaVersion'] in {1,2}, 'aggregate.schemaVersion must be 1 or 2'
    if args.schema is not None: assert summary['schemaVersion']==args.schema, 'requested schema differs'
    if summary.get('schemaVersion')==2:
        print(json.dumps(labeled('aggregate '+str(args.summary),aggregate2,args.summary,args.status),ensure_ascii=False))
        return
    keys(summary, AGG)
    assert summary['schemaVersion']==1 and summary['reportType']=='aggregate'
    assert summary['status']==args.status
    assert summary['exitCode']==(0 if args.status=='PASS' else 1)
    utc(summary['startedAt']); count(summary['durationMs']); failure(summary['failure'])
    reports = []
    seen = set()
    for ref in summary['executionReports']:
        keys(ref, REF)
        raw = Path(ref['reportPath'])
        path = raw if raw.is_absolute() else ROOT/raw
        if not path.exists(): path = args.summary.parent/raw
        assert path.resolve() not in seen, 'duplicate execution reference'
        seen.add(path.resolve())
        report = execution(path, args.screenshot)
        assert report['runId']==summary['runId']
        for field in ['testId','backend','status','exitCode','processExitCode','terminalState']:
            assert ref[field]==report[field], field
        reports.append(report)
    passed = sum(r['status']=='PASS' for r in reports)
    failed = len(reports)-passed
    not_run = sum(r['processTermination']=='not_started' for r in reports)
    expected_counts = {'totalCount':len(reports),'passedCount':passed,'failedCount':failed,'notRunCount':not_run}
    for field, expected in expected_counts.items(): count(summary[field]); assert summary[field]==expected, field
    if args.status=='PASS': assert reports and failed==0 and not_run==0 and summary['failure'] is None
    if args.failure_expected is not None:
        failures = [r['result']['failure'] for r in reports if r['result']['failure'] is not None]
        assert any(f['expected']==args.failure_expected and f['actual']==args.failure_actual for f in failures), failures
    print(json.dumps({'status':summary['status'],'runId':summary['runId'],**expected_counts},ensure_ascii=False))

if __name__=='__main__':
    try: main()
    except (AssertionError,ValueError,KeyError,TypeError,OSError) as error:
        print(json.dumps({'valid':False,'error':str(error)},ensure_ascii=False))
        raise SystemExit(1)
