<template>
  <nav class="navbar bg-primary navbar-expand-lg navbar-dark">
    <button
      class="navbar-toggler"
      type="button"
      data-toggle="collapse"
      data-target="#navbarNav"
      aria-controls="navbarNav"
      aria-expanded="false"
      aria-label="Toggle navigation"
      @click="toggleMenuBar = !toggleMenuBar"
    >
      <span class="navbar-toggler-icon"></span>
    </button>
    <a v-if="logo" class="navbar-brand" :href="siteRoot">
      <img :src="logo" alt="brand-logo" height="30" />
    </a>
    <div
      class="collapse navbar-collapse"
      :class="{ show: toggleMenuBar }"
      id="navbarNav"
    >
      <ul class="navbar-nav" v-if="items">
        <li
          v-for="item in permittedItems"
          :key="item.label"
          class="nav-item"
          :class="{
            active: item.active,
            dropdown: item.submenu,
          }"
        >
          <ButtonDropdown
            class="nav-item"
            v-if="item.submenu && item.submenu.length > 0"
            :label="item.label"
            icon="caret-down"
            :isMenuItem="true"
          >
            <a
              v-for="sub in item.submenu"
              class="dropdown-item"
              :href="addBaseUrl(sub.href)"
              :key="sub.label"
              :target="sub.newWindow ? '_blank' : '_self'"
              @click="navigate(addBaseUrl(sub.href))"
              >{{ sub.label }}</a
            >
          </ButtonDropdown>
          <a
            v-else
            class="nav-link"
            :href="addBaseUrl(item.href)"
            :target="item.newWindow ? '_blank' : '_self'"
            @click="navigate(addBaseUrl(item.href))"
            >{{ item.label }}
          </a>
        </li>
      </ul>
    </div>
    <slot />
  </nav>
</template>

<script>
import {
  fillInBasePath,
  getSchemaSegment,
  withBasePath,
} from "../../../../metadata-utils/src/basePath";
import ButtonDropdown from "../forms/ButtonDropdown.vue";

/** You can use the slot to put a component in the right of menu, e.g. an 'Account' component */
export default {
  components: {
    ButtonDropdown,
  },
  props: {
    /** the navbar items in format {name:'name', href:'href',role:[], submenu:[]}.
     * If href is null then you will return to baseURL.
     * Href is prefixed with 'baseURL' unless startwith 'http' or '/'.
     * '{basePath}' in href is replaced by the path that EMX2 is served from.
     * If role then menu items are filtered based on session.roles.
     * Submenu is optional
     */
    items: Array,
    /** logo to show*/
    logo: String,
    /** session information, so we can check role permissions */
    session: Object,
    /** prefix for relative href. Will default to schema name, i.e. first directory in path, e.g. "/pet store/ */
    baseURL: {
      type: String,
      default: () => {
        let path = getSchemaSegment(window.location.pathname);
        //add trailing slash if path; when in root we return only /
        return withBasePath("/" + (path ? path + "/" : ""));
      },
    },
  },
  data: function () {
    return {
      toggleMenuBar: false,
    };
  },
  computed: {
    siteRoot() {
      return withBasePath("/");
    },
    permittedItems() {
      return this.items.filter(this.permitted);
    },
    homeUrl() {
      const findFirst = (menu) => {
        return menu.find((item) => {
          //will be first non-submenu item that is permitted
          if (item.href) {
            return item;
          }

          // in case it is a item with submenu and without href, find first submenu item
          if (item.submenu) {
            return findFirst(item.submenu.filter(this.permitted));
          }
        });
      };

      const firstItem = findFirst(this.permittedItems);

      //default: go home
      return firstItem ? this.addBaseUrl(firstItem.href) : this.baseURL;
    },
  },
  methods: {
    addBaseUrl(link) {
      const href = link && fillInBasePath(link);
      // fully qualified URLs or relative URL navigation supported (although we should deprecate the '../' option
      if (
        href &&
        (href.startsWith("http://") ||
          href.startsWith("https://") ||
          href.startsWith("/") ||
          href.startsWith(".."))
      ) {
        return href;
      } else {
        //relative paths use the baseURL
        return this.baseURL + (href ? href : "");
      }
    },
    navigate(href) {
      window.location.href = href;
      if (href.includes("#")) {
        // Force reload to have our links with anchors work.
        window.location.reload(true);
      }
      return false; // This makes the a tag not use its navigation
    },
    permitted(item) {
      if (!item.role || this.session?.admin) {
        return true;
      } else if (
        item.role === "Signed in" &&
        this.session?.email !== "anonymous"
      ) {
        return true;
      } else if (this.session?.roles?.includes(item.role)) {
        return true;
      } else if (item.role === "Viewer") {
        return this.hasTablePermission((permission) => permission.canView);
      } else if (item.role === "Editor") {
        return this.hasTablePermission(
          (permission) =>
            permission.canInsert || permission.canUpdate || permission.canDelete
        );
      } else {
        return false;
      }
    },
    hasTablePermission(permissionFunction) {
      return this.session?.tablePermissions?.some(permissionFunction) ?? false;
    },
  },
};
</script>

<docs>
<template>
  <div>Simple example ( should not show admin if user is not in admin role)
    <MolgenisMenu logo="assets/img/molgenis_logo_white.png" :items="[
        {label:'Home',href:'', active:true},
        {label:'My search',href:'http://google.com'},
        {label:'My movies',href:'http://youtube.com'},
        {label: 'Admin', href: '../central/#/admin', role: 'Admin'}
     ]">Something in the slot
    </MolgenisMenu>
    Example with submenu
    <MolgenisMenu logo="assets/img/molgenis_logo_white.png" :items="[
        {label:'Home',href:'', active:true},
        {label:'My search',href:'http://google.com', role:'Manager'},
        {label:'My sub',href:'http://youtube.com', submenu:
          [{label:'My other search',href:'http://bing.com'}]
        }
     ]" :session="{roles:['Viewer']}">Something in the slot
    </MolgenisMenu>
  </div>
</template>
</docs>
