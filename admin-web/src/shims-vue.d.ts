declare module '*.vue' {
  import Vue from 'vue';
  export default Vue;
}

declare module '*.png' {
  const value: string
  export default value
}

declare module 'is-promise'

declare module '@/config.json'