// Carga do k6 para a medição de desempenho em laboratório (VAL-02): a API do navegador sob uma taxa
// de chegada constante, com a mistura de leituras e escritas de uma equipe trabalhando nos projetos
// dela.
//
// Por que estas escolhas:
//   - Taxa de chegada constante, e não um número fixo de usuários virtuais: a hipótese é dita em
//     requisições por segundo (50 por 10 minutos), e um servidor lento não pode baixar a carga
//     oferecida (geradores de laço fechado escondem latência desse jeito).
//   - Quatro pessoas, cada uma na própria organização, se revezam: 12,5 requisições por segundo de
//     cada uma ficam abaixo do limite por pessoa (20 por segundo sustentadas, ADR-019), então toda
//     resposta mede a aplicação, e nenhuma é 429. Um 429 conta como falha aqui.
//   - 90% de leituras, 10% de escritas (criação de tarefa, e mudança de tarefa como leitura seguida
//     de escrita com If-Match). A hipótese do p95 de 200 ms é sobre leituras, então são elas que
//     levam a marca kind=read e o limite; as escritas são medidas e relatadas à parte.
//   - O primeiro minuto roda a 20 requisições por segundo e fica fora dos limites (aquecimento:
//     compilação JIT, pool de conexões, caches do PostgreSQL).
//
// Entrada: /work/dataset.json, gravado por scripts/performance/load-test.sh (sessões, tokens de
// CSRF e identificadores; nunca impressos). Saída: o resumo do k6, exportado como JSON pelo mesmo
// script.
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
    // A hipótese testada. Um limite que falha marca a execução, não a interrompe.
    'http_req_duration{phase:measured,kind:read}': ['p(95)<200'],
    'http_req_failed{phase:measured}': ['rate<0.01'],
    // As requisições e iterações de cada fase, relatadas à parte: o total do k6 mistura o
    // aquecimento, e uma iteração que muda uma tarefa envia duas requisições.
    'http_reqs{phase:warmup}': ['count>=0'],
    'http_reqs{phase:measured}': ['count>=0'],
    'iterations{phase:warmup}': ['count>=0'],
    'iterations{phase:measured}': ['count>=0'],
    // Séries por tipo, para o resumo relatá-las mesmo sem um limite próprio.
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
    // Leitura seguida de escrita: o ETag da leitura é a precondição da mudança (API-04).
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
    // Duas mudanças da mesma tarefa podem se cruzar: quem perde recebe 412, que é o contrato
    // funcionando, não uma falha da aplicação.
    check(updated, { 'update_task 200 or 412': (r) => r.status === 200 || r.status === 412 });
  }
}
