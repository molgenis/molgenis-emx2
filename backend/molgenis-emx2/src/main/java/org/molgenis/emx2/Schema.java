package org.molgenis.emx2;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface Schema {

  Database getDatabase();

  SchemaMetadata getMetadata();

  Collection<String> getTableNames();

  List<String> getInheritedRolesForActiveUser();

  Table create(TableMetadata table);

  void create(TableMetadata... table);

  Table getTable(String name);

  List<Table> getTablesSorted();

  void dropTable(String name);

  Query query(String tableName);

  List<Row> retrieveSql(String sql);

  List<Row> retrieveSql(String sql, Map<String, ?> params);

  Query agg(String tableName);

  Query groupBy(String tableName);

  Query cube(String tableName);

  Query facet(String tableName, SelectPath... paths);

  Query query(String field, SelectColumn... selection);

  void migrate(SchemaMetadata from);

  void tx(Transaction transaction);

  void discard(SchemaMetadata schema);

  void addMember(Username username, String role);

  List<Member> getMembers();

  void removeMembers(Member... members);

  void removeMembers(List<Member> members);

  void removeMember(Username username);

  List<String> getRoles();

  String getRoleForUser(Username username);

  List<String> getInheritedRolesForUser(Username username);

  String getRoleForActiveUser();

  String getName();

  default List<Change> getChanges(int limit) {
    return getChanges(limit, 0);
  }

  List<Change> getChanges(int limit, int offset);

  Integer getChangesCount();

  String getSettingValue(String key);

  boolean hasSetting(String emailHost);

  Table getTableById(String id);

  Table getTableByNameOrIdCaseInsensitive(String name);

  boolean hasTableWithNameOrIdCaseInsensitive(String fileName);

  void createRole(String roleName);

  void deleteRole(String roleName);

  void grant(String roleName, TablePermission permission);

  void revoke(String roleName, String tableName);

  Role getRoleInfo(String roleName);

  List<Role> getRoleInfos();

  List<TablePermission> getPermissionsForActiveUser();

  Map<String, TablePermission> getPermissionsByTableForActiveUser();
}
