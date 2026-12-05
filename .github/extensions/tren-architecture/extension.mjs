import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { createCanvas, joinSession } from '@github/copilot-sdk/extension';
import declaration from './extension.json' with { type: 'json' };

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const liveInstances = new Map();

const actionHandlers = {
  reset_view: async ({ instanceId }) => {
    const instance = liveInstances.get(instanceId);
    if (!instance) {
      throw new Error('Architecture canvas instance is not open');
    }

    instance.currentFilter = 'all';
    instance.sendState();
    return { filter: 'all' };
  },
};

const session = await joinSession({
  canvases: declaration.canvases.map((canvas) =>
    createCanvas({
      ...canvas,
      actions: canvas.actions?.map((action) => ({
        ...action,
        handler: actionHandlers[action.name],
      })),
      open: async ({ instanceId }) => {
        let instance = liveInstances.get(instanceId);
        if (instance) {
          return instance.url;
        }

        let subscribers = new Set();
        let currentFilter = 'all';

        const server = http.createServer((request, response) => {
          const url = new URL(request.url, 'http://127.0.0.1');

          if (url.pathname === '/events') {
            response.writeHead(200, {
              'Content-Type': 'text/event-stream',
              'Cache-Control': 'no-cache',
              Connection: 'keep-alive',
            });
            subscribers.add(response);
            response.write(`data: ${JSON.stringify({ filter: currentFilter })}\n\n`);
            request.on('close', () => subscribers.delete(response));
            return;
          }

          if (url.pathname === '/reset') {
            currentFilter = 'all';
            subscribers.forEach((subscriber) => {
              subscriber.write('data: {"filter":"all"}\n\n');
            });
            response.writeHead(200, { 'Content-Type': 'application/json' });
            response.end('{"filter":"all"}');
            return;
          }

          if (url.pathname === '/') {
            const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
            response.writeHead(200, {
              'Content-Type': 'text/html; charset=utf-8',
              'Cache-Control': 'no-store',
            });
            response.end(html);
            return;
          }

          response.writeHead(404);
          response.end('Not found');
        });

        await new Promise((resolve, reject) => {
          server.once('error', reject);
          server.listen(0, '127.0.0.1', resolve);
        });

        const address = server.address();
        const url = `http://127.0.0.1:${address.port}/`;
        instance = {
          url,
          server,
          subscribers,
          currentFilter,
          sendState: () => {
            instance.subscribers.forEach((subscriber) => {
              subscriber.write(`data: ${JSON.stringify({ filter: instance.currentFilter })}\n\n`);
            });
          },
        };
        liveInstances.set(instanceId, instance);

        return url;
      },
      onClose: async ({ instanceId }) => {
        const instance = liveInstances.get(instanceId);
        if (!instance) return;

        instance.subscribers.forEach((subscriber) => subscriber.end());
        await new Promise((resolve) => instance.server.close(resolve));
        liveInstances.delete(instanceId);
      },
    }),
  ),
});
