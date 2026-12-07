<template>
  <el-result icon="warning" title="页面不存在">
    <template #extra><el-button @click="$router.push('/')">回首页</el-button></template>
  </el-result>
</template>
