/// <reference types="vitest/config" />
import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { fileURLToPath, URL } from 'node:url';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  return {
    plugins: [react()],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: {
      port: 5173,
      proxy: {
        // Em dev, o backend roda em 127.0.0.1:8081 (docker-compose.dev.yml ou mvn spring-boot:run)
        '/api': { target: env.VITE_API_PROXY_TARGET ?? 'http://localhost:8081', changeOrigin: true },
      },
    },
    build: {
      sourcemap: false,
      // antd é carregado como chunk próprio e cacheado por longo prazo pelo nginx
      chunkSizeWarningLimit: 1000,
      rollupOptions: {
        output: {
          manualChunks(id: string) {
            if (id.includes('node_modules/antd') || id.includes('node_modules/@ant-design')) return 'antd';
            if (id.includes('node_modules/recharts') || id.includes('node_modules/d3-')) return 'charts';
            if (id.includes('node_modules')) return 'vendor';
            return undefined;
          },
        },
      },
    },
    test: {
      environment: 'jsdom',
      globals: true,
      setupFiles: ['./src/test/setup.ts'],
      css: false,
    },
  };
});
