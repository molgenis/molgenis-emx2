import FloatingVue from "floating-vue";
import "floating-vue/dist/style.css";
import { config } from "@vue/test-utils";

config.global.plugins = [FloatingVue];

window.HTMLElement.prototype.scrollIntoView = () => undefined;
