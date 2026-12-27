// k6 workload of the laboratory performance measurement (VAL-02): the browser API under a constant
// arrival rate, with the read and write mix of a team working in its projects.
//
// Why these choices:
//   - Constant arrival rate, not a fixed number of virtual users: the hypothesis is stated in
//     requests per second (50 for 10 minutes), and a slow server must not lower the offered load
//     (closed-loop load generators hide latency that way).
//   - Four people, each in their own organization, take turns: 12.5 requests per second each stays
//     under the per-person rate limit (20 per second sustained, ADR-019), so every answer measures
//     the application and none is a 429. A 429 counts as a failure here.
//   - 90% reads, 10% writes (task creation, and task update as read-modify-write with If-Match).
//     The 200 ms p95 hypothesis is about reads, so reads carry the tag kind=read and the threshold;
//     writes are measured and reported separately.
//   - The first minute runs at 20 requests per second and is excluded from the thresholds (warm-up:
//     JIT compilation, connection pool, PostgreSQL caches).
//
// Input: /work/dataset.json, written by scripts/performance/load-test.sh (sessions, CSRF tokens and
// identifiers; never printed). Output: the k6 summary, exported as JSON by the same script.
import http from 'k6/http';
import { check } from 'k6';

const dataset = JSON.parse(open('/work/dataset.json'));
const BASE = dataset.base;
const RATE = Number(__ENV.RATE || 50);
const DURATION = __ENV.DURATION || '10m';

export const options = {
  discardResponseBodies: false,
  scenarios: {
    warmup: {
      executor: 'constant-arrival-rate',
      rate: 20,
      timeUnit: '1s',
      duration: '1m',
      preAllocatedVUs: 20,
      maxVUs: 100,
      tags: { phase: 'warmup' },
    },
    measured: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      startTime: '1m',
      preAllocatedVUs: 40,
      maxVUs: 200,
      tags: { phase: 'measured' },
    },
  },
  thresholds: {
    // The hypothesis under test. A threshold that fails marks the run, it does not stop it.
    'http_req_duration{phase:measured,kind:read}': ['p(95)<200'],
    'http_req_failed{phase:measured}': ['rate<0.01'],
    // Requests and iterations of each phase, reported apart: the total of k6 mixes the warm-up in,
    // and an iteration that updates a task sends two requests.
    'http_reqs{phase:warmup}': ['count>=0'],
    'http_reqs{phase:measured}': ['count>=0'],
    'iterations{phase:warmup}': ['count>=0'],
    'iterations{phase:measured}': ['count>=0'],
    // Per-kind series, so the summary reports them even without a limit of their own.
    'http_req_duration{phase:measured,kind:write}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:list_projects}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:read_project}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:list_tasks}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:read_task}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:read_organization}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:create_task}': ['p(95)>=0'],
    'http_req_duration{phase:measured,operation:update_task}': ['p(95)>=0'],
  },
  summaryTrendStats: ['min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max', 'avg'],
};

function pick(list, n) {
  return list[n % list.length];
}

function headers(person, extra) {
  return Object.assign(
    {
      Cookie: `NEXUS_SESSION=${person.session}; XSRF-TOKEN=${person.csrf}`,
      'X-XSRF-TOKEN': person.csrf,
      Accept: 'application/json',
    },
    extra || {},
  );
}

function get(person, path, operation) {
  const response = http.get(`${BASE}${path}`, {
    headers: headers(person),
    tags: { kind: 'read', operation },
  });
  check(response, { [`${operation} 200`]: (r) => r.status === 200 });
  return response;
}

export default function () {
  const n = __ITER + __VU * 7919;
  const person = pick(dataset.people, n);
  const organization = `/app/api/v1/organizations/${person.tenantId}`;
  const project = pick(person.projects, Math.floor(n / 4));
  const projectPath = `${organization}/projects/${project.id}`;
  const task = pick(project.tasks, Math.floor(n / 16));
  const roll = (n * 37) % 100;

  if (roll < 25) {
    get(person, `${organization}/projects?limit=20`, 'list_projects');
  } else if (roll < 45) {
    get(person, projectPath, 'read_project');
  } else if (roll < 65) {
    get(person, `${projectPath}/tasks?limit=20`, 'list_tasks');
  } else if (roll < 80) {
    get(person, `${projectPath}/tasks/${task}`, 'read_task');
  } else if (roll < 90) {
    get(person, organization, 'read_organization');
  } else if (roll < 96) {
    const created = http.post(
      `${BASE}${projectPath}/tasks`,
      JSON.stringify({ title: `Carga ${n}` }),
      {
        headers: headers(person, { 'Content-Type': 'application/json' }),
        tags: { kind: 'write', operation: 'create_task' },
      },
    );
    check(created, { 'create_task 201': (r) => r.status === 201 });
  } else {
    // Read-modify-write: the ETag of the read is the precondition of the update (API-04).
    const read = http.get(`${BASE}${projectPath}/tasks/${task}`, {
      headers: headers(person),
      tags: { kind: 'write', operation: 'update_task_read' },
    });
    const updated = http.patch(
      `${BASE}${projectPath}/tasks/${task}`,
      JSON.stringify({ title: `Revisada ${n}` }),
      {
        headers: headers(person, {
          'Content-Type': 'application/json',
          'If-Match': read.headers.Etag || read.headers.ETag || '',
        }),
        tags: { kind: 'write', operation: 'update_task' },
        responseCallback: http.expectedStatuses(200, 412),
      },
    );
    // Two updates of the same task can cross: the loser gets 412, which is the contract working,
    // not a failure of the application.
    check(updated, { 'update_task 200 or 412': (r) => r.status === 200 || r.status === 412 });
  }
}
